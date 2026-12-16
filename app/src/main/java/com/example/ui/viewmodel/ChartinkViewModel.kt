package com.example.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.model.Candle
import com.example.data.model.SavedScreener
import com.example.data.model.Scanner
import com.example.data.model.ScannerCustomVersion
import com.example.data.model.ScreenerClause
import com.example.data.model.Stock
import com.example.data.network.ChartinkProNetworkClient
import com.example.data.network.ChartinkScannedStockDto
import com.example.data.network.DhanBrokerManager
import com.example.data.network.DhanBrokerStatus
import com.example.data.repository.StockRepository
import com.example.data.firebase.FirebaseAuthManager
import com.example.data.firebase.FirebaseTradingRepository
import com.example.data.firebase.UserCustomScanner
import com.example.data.remote.NewsSentimentRepository
import com.example.data.remote.NewsSentimentService
import com.example.data.remote.PortfolioAiRepository
import com.example.data.remote.unwrapFirestoreError
import com.example.domain.model.NewsSentimentUiState
import com.google.firebase.auth.FirebaseUser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

class ChartinkViewModel(
  private val dhanBrokerManager: DhanBrokerManager = DhanBrokerManager(),
  private val networkClient: ChartinkProNetworkClient = ChartinkProNetworkClient(dhanBrokerManager),
  private val repository: StockRepository = StockRepository(networkClient),
  private val newsSentimentRepository: NewsSentimentService = NewsSentimentRepository(),
  private val aiService: PortfolioAiRepository = PortfolioAiRepository()
) : ViewModel() {

  private var appContext: android.content.Context? = null

  var authManager: FirebaseAuthManager? = null
    private set
  var firestoreRepo: FirebaseTradingRepository? = null
    private set

  val showFirebaseAccountDialog = MutableStateFlow(false)
  val firebaseUser = MutableStateFlow<FirebaseUser?>(null)
  val isFirebaseAuthenticating = MutableStateFlow(false)
  val firebaseAuthError = MutableStateFlow<String?>(null)
  val syncedWatchlistCount = MutableStateFlow(0)
  private val _isCloudSynced = MutableStateFlow(false)
  val isCloudSynced: StateFlow<Boolean> = _isCloudSynced.asStateFlow()
  private val _isCloudSyncEnabled = MutableStateFlow(true)
  val isCloudSyncEnabled: StateFlow<Boolean> = _isCloudSyncEnabled.asStateFlow()
  private val _cloudSyncError = MutableStateFlow<String?>(null)
  val cloudSyncError: StateFlow<String?> = _cloudSyncError.asStateFlow()

  private val _newsSentimentState = MutableStateFlow<NewsSentimentUiState>(NewsSentimentUiState.Idle)
  val newsSentimentState: StateFlow<NewsSentimentUiState> = _newsSentimentState.asStateFlow()

  private val _selectedStockAiState = MutableStateFlow<AiStockUiState>(AiStockUiState.Idle)
  val selectedStockAiState: StateFlow<AiStockUiState> = _selectedStockAiState.asStateFlow()

  private var cloudSyncJob: Job? = null
  private var sentimentLoadJob: Job? = null
  private var stockAiLoadJob: Job? = null
  @Volatile
  private var latestProfileDefaultId: String? = null

  val stocks = repository.stocks
  val dashboards = repository.dashboards
  val currentDashboard = repository.currentDashboard
  val watchlistSymbols = repository.watchlistSymbols
  val watchlistGroups = repository.watchlistGroups
  val savedScreeners = repository.savedScreeners
  val alerts = repository.alerts
  val liveSyncStatus = repository.liveSyncStatus
  val isAtlasDashboardLiveSynced = repository.isAtlasDashboardLiveSynced

  private val _selectedStock = MutableStateFlow<Stock?>(null)
  val selectedStock: StateFlow<Stock?> = _selectedStock.asStateFlow()

  private val _lastSelectedStockSymbol = MutableStateFlow("RELIANCE")
  val lastSelectedStockSymbol: StateFlow<String> = _lastSelectedStockSymbol.asStateFlow()

  private val _lastSelectedStockExchange = MutableStateFlow("NSE")
  val lastSelectedStockExchange: StateFlow<String> = _lastSelectedStockExchange.asStateFlow()

  private val _dhanBrokerStatus = MutableStateFlow(dhanBrokerManager.currentStatus())
  val dhanBrokerStatus: StateFlow<DhanBrokerStatus> = _dhanBrokerStatus.asStateFlow()

  private val _dhanAuthErrorMessage = MutableStateFlow<String?>(null)
  val dhanAuthErrorMessage: StateFlow<String?> = _dhanAuthErrorMessage.asStateFlow()

  private val _isConnectingDhan = MutableStateFlow(false)
  val isConnectingDhan: StateFlow<Boolean> = _isConnectingDhan.asStateFlow()

  private val _selectedTimeframe = MutableStateFlow("1D")
  val selectedTimeframe: StateFlow<String> = _selectedTimeframe.asStateFlow()

  fun syncLiveAtlasWidgetsFromHtml(html: String) {
    if (html.isBlank()) return
    viewModelScope.launch(Dispatchers.IO) {
      repository.syncLiveAtlasWidgetsFromHtml(html, dashboardId = "488230")
    }
  }

  fun syncLiveAtlasWidgetsFromDomJson(widgetsJson: String) {
    if (widgetsJson.isBlank()) return
    viewModelScope.launch(Dispatchers.IO) {
      repository.syncLiveAtlasWidgetsFromDomJson(widgetsJson, dashboardId = "488230")
    }
  }

  private val _activeOverlays = MutableStateFlow<Set<String>>(
    setOf("SMA", "EMA20", "VWAP", "Supertrend", "Volume", "VOL", "RSI")
  )
  val activeOverlays: StateFlow<Set<String>> = _activeOverlays.asStateFlow()

  private val _activeDrawingTool = MutableStateFlow(com.example.ui.components.ChartDrawingTool.CURSOR)
  val activeDrawingTool: StateFlow<com.example.ui.components.ChartDrawingTool> = _activeDrawingTool.asStateFlow()

  private val _chartAnnotations = MutableStateFlow<Map<String, List<com.example.ui.components.ChartAnnotation>>>(emptyMap())
  val chartAnnotations: StateFlow<Map<String, List<com.example.ui.components.ChartAnnotation>>> = _chartAnnotations.asStateFlow()

  private val _candles = MutableStateFlow<List<Candle>>(emptyList())
  val candles: StateFlow<List<Candle>> = _candles.asStateFlow()

  private val _isLoadingCandles = MutableStateFlow(false)
  val isLoadingCandles: StateFlow<Boolean> = _isLoadingCandles.asStateFlow()

  private val _candlesError = MutableStateFlow<String?>(null)
  val candlesError: StateFlow<String?> = _candlesError.asStateFlow()

  private var candlesLoadJob: Job? = null

  private val _marketIndices = MutableStateFlow<List<com.example.ui.components.MarketIndex>>(emptyList())
  val marketIndices: StateFlow<List<com.example.ui.components.MarketIndex>> = _marketIndices.asStateFlow()

  private val _ttmCandles = MutableStateFlow<List<Candle>>(emptyList())
  val ttmCandles: StateFlow<List<Candle>> = _ttmCandles.asStateFlow()

  private val _searchQuery = MutableStateFlow("")
  val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

  private val _selectedCategory = MutableStateFlow("All")
  val selectedCategory: StateFlow<String> = _selectedCategory.asStateFlow()

  // Chartink refresh controls (active only on Atlas during valid Indian market hours)
  private val _isAutoRefresh = MutableStateFlow(true)
  // Chartink-only workload gate: pause its polling while Grow/Portfolio/Watchlist is visible.
  private val _isAtlasTabActive = MutableStateFlow(true)
  val isAutoRefresh: StateFlow<Boolean> = _isAutoRefresh.asStateFlow()

  private val _refreshIntervalSec = MutableStateFlow(
    if (com.example.util.MarketHoursUtil.isIndianMarketOpen()) {
      com.example.util.MarketHoursUtil.getRecommendedRefreshIntervalSec()
    } else 60
  )
  val refreshIntervalSec: StateFlow<Int> = _refreshIntervalSec.asStateFlow()

  private val _refreshCountdown = MutableStateFlow(60)
  val refreshCountdown: StateFlow<Int> = _refreshCountdown.asStateFlow()

  private val _isMarketOpen = MutableStateFlow(com.example.util.MarketHoursUtil.isIndianMarketOpen())
  val isMarketOpen: StateFlow<Boolean> = _isMarketOpen.asStateFlow()

  private val _marketDataTelemetry = MutableStateFlow(com.example.util.MarketDataTelemetry())
  val marketDataTelemetry: StateFlow<com.example.util.MarketDataTelemetry> = _marketDataTelemetry.asStateFlow()

  private val _webRefreshTriggerCount = MutableStateFlow(0)
  val webRefreshTriggerCount: StateFlow<Int> = _webRefreshTriggerCount.asStateFlow()

  private val _isLiveWebViewMode = MutableStateFlow(false)
  val isLiveWebViewMode: StateFlow<Boolean> = _isLiveWebViewMode.asStateFlow()

  private val _lastUpdatedTime = MutableStateFlow(
    if (com.example.util.MarketHoursUtil.isIndianMarketOpen()) {
      "Last Fetch: ${SimpleDateFormat("hh:mm:ss a", Locale.US).apply { timeZone = com.example.util.MarketHoursUtil.IST_TIME_ZONE }.format(Date())} IST"
    } else {
      "MARKET CLOSED • Next: ${com.example.util.MarketHoursUtil.evaluateMarketSession().nextOpenDescription}"
    }
  )
  val lastUpdatedTime: StateFlow<String> = _lastUpdatedTime.asStateFlow()

  private val _quickAnalysisStock = MutableStateFlow<Stock?>(null)
  val quickAnalysisStock: StateFlow<Stock?> = _quickAnalysisStock.asStateFlow()

  private val _isRefreshUpdating = MutableStateFlow(false)
  val isRefreshUpdating: StateFlow<Boolean> = _isRefreshUpdating.asStateFlow()

  private val _refreshWarning = MutableStateFlow<String?>(null)
  val refreshWarning: StateFlow<String?> = _refreshWarning.asStateFlow()

  private val _isViewingStockDetail = MutableStateFlow(false)
  val isViewingStockDetail: StateFlow<Boolean> = _isViewingStockDetail.asStateFlow()

  private val _isRefreshingStockDetail = MutableStateFlow(false)
  val isRefreshingStockDetail: StateFlow<Boolean> = _isRefreshingStockDetail.asStateFlow()

  private val _stockDetailLastUpdatedMillis = MutableStateFlow(0L)
  val stockDetailLastUpdatedMillis: StateFlow<Long> = _stockDetailLastUpdatedMillis.asStateFlow()

  private val _isViewingWatchlist = MutableStateFlow(false)
  val isViewingWatchlist: StateFlow<Boolean> = _isViewingWatchlist.asStateFlow()

  private val _isRefreshingWatchlistPrices = MutableStateFlow(false)
  val isRefreshingWatchlistPrices: StateFlow<Boolean> = _isRefreshingWatchlistPrices.asStateFlow()

  // Pro Manual Screener Multi-Clause State
  private val _customSegment = MutableStateFlow("Cash")
  val customSegment: StateFlow<String> = _customSegment.asStateFlow()

  private val _matchAllClauses = MutableStateFlow(true) // true = ALL (AND), false = ANY (OR)
  val matchAllClauses: StateFlow<Boolean> = _matchAllClauses.asStateFlow()

  private val _screenerClauses = MutableStateFlow<List<ScreenerClause>>(emptyList())
  val screenerClauses: StateFlow<List<ScreenerClause>> = _screenerClauses.asStateFlow()

  private val _rawQueryOverride = MutableStateFlow("")
  val rawQueryOverride: StateFlow<String> = _rawQueryOverride.asStateFlow()

  private val _customScanResults = MutableStateFlow<List<Stock>>(emptyList())
  val customScanResults: StateFlow<List<Stock>> = _customScanResults.asStateFlow()

  private val _isScanningNetwork = MutableStateFlow(false)
  val isScanningNetwork: StateFlow<Boolean> = _isScanningNetwork.asStateFlow()

  private val _showMpCandleChartForStock = MutableStateFlow<Stock?>(null)
  val showMpCandleChartForStock: StateFlow<Stock?> = _showMpCandleChartForStock.asStateFlow()

  private val _selectedChartTab = MutableStateFlow("MP_CANDLE")
  val selectedChartTab: StateFlow<String> = _selectedChartTab.asStateFlow()

  // Filtered scanners for current dashboard
  val filteredScanners: StateFlow<List<Scanner>> = combine(
    currentDashboard,
    selectedCategory,
    searchQuery
  ) { dashboard, category, query ->
    val list = dashboard?.scanners ?: emptyList()
    list.filter { scanner ->
      val matchesCat = category == "All" || scanner.category.equals(category, ignoreCase = true)
      val matchesQuery = query.isBlank() ||
        scanner.title.contains(query, ignoreCase = true) ||
        scanner.chartinkQuery.contains(query, ignoreCase = true) ||
        scanner.stockSymbols.any { it.contains(query, ignoreCase = true) }
      matchesCat && matchesQuery
    }
  }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

  init {
    // Immediate startup sync so market indices & quotes are never stale pre-fetched placeholders
    triggerAutoRefreshTick(isManual = false)

    // Lifecycle-aware Auto-Refresh Timer: runs ONLY when Atlas tab is visible AND app is foregrounded
    viewModelScope.launch {
      combine(
        _isAtlasTabActive,
        com.example.GrowApplication.isActivePollingAllowedFlow
      ) { atlasActive, pollingAllowed ->
        atlasActive && pollingAllowed
      }.distinctUntilChanged()
        .collectLatest { active ->
          evaluateMarketAndCountdownTick()
          if (!active) return@collectLatest
          while (isActive) {
            val open = com.example.util.MarketHoursUtil.isIndianMarketOpen()
            delay(if (open) 1_000L else 60_000L)
            evaluateMarketAndCountdownTick()
          }
        }
    }
  }

  fun evaluateMarketAndCountdownTick(nowMillis: Long = System.currentTimeMillis()) {
    val session = com.example.util.MarketHoursUtil.evaluateMarketSession(nowMillis)
    val wasOpen = _isMarketOpen.value
    _isMarketOpen.value = session.isOpen

    if (_refreshIntervalSec.value < 60) {
      _refreshIntervalSec.value = 60
    }

    if (!_isAtlasTabActive.value || !session.isOpen) {
      _refreshCountdown.value = _refreshIntervalSec.value
      if (!session.isOpen) {
        _marketDataTelemetry.value = _marketDataTelemetry.value.copy(
          marketStatus = "CLOSED • Last Exchange Close",
          isMarketOpen = false,
          refreshState = com.example.util.DashboardRefreshState.MARKET_CLOSED,
          nextMarketOpenText = session.nextOpenDescription,
          sessionReason = session.reason
        )
      }
      return
    }

    if (_isAutoRefresh.value && !_isRefreshUpdating.value) {
      val next = _refreshCountdown.value - 1
      if (next <= 0) {
        _refreshCountdown.value = _refreshIntervalSec.value
        triggerAutoRefreshTick(isManual = false, nowMillis = nowMillis)
      } else {
        _refreshCountdown.value = next
        if (_marketDataTelemetry.value.refreshState == com.example.util.DashboardRefreshState.UPDATED_JUST_NOW && next <= (_refreshIntervalSec.value - 4)) {
          _marketDataTelemetry.value = _marketDataTelemetry.value.copy(
            refreshState = com.example.util.DashboardRefreshState.UPDATED_60S
          )
        }
      }
    }
  }

  fun triggerAutoRefreshTick(isManual: Boolean = false, nowMillis: Long = System.currentTimeMillis()) {
    if (!_isAtlasTabActive.value && !isManual) return
    val session = com.example.util.MarketHoursUtil.evaluateMarketSession(nowMillis)
    _isMarketOpen.value = session.isOpen

    if (!session.isOpen && !isManual) {
      _refreshCountdown.value = _refreshIntervalSec.value.coerceAtLeast(60)
      _marketDataTelemetry.value = _marketDataTelemetry.value.copy(
        marketStatus = "CLOSED • Last Exchange Close",
        isMarketOpen = false,
        refreshState = com.example.util.DashboardRefreshState.MARKET_CLOSED,
        nextMarketOpenText = session.nextOpenDescription,
        sessionReason = session.reason
      )
      return
    }

    if (_isRefreshUpdating.value) return // Prevent duplicate overlapping refresh requests

    if (_refreshIntervalSec.value < 60) _refreshIntervalSec.value = 60
    _refreshCountdown.value = _refreshIntervalSec.value

    _isRefreshUpdating.value = true
    _refreshWarning.value = null
    val istFormat = SimpleDateFormat("hh:mm:ss a", Locale.US).apply {
      timeZone = com.example.util.MarketHoursUtil.IST_TIME_ZONE
    }
    val fetchTimeStr = "${istFormat.format(Date(nowMillis))} IST"

    _marketDataTelemetry.value = _marketDataTelemetry.value.copy(
      marketStatus = if (session.isOpen) "OPEN" else "CLOSED • Last Exchange Close",
      isMarketOpen = session.isOpen,
      refreshState = com.example.util.DashboardRefreshState.UPDATING,
      lastFetchTime = fetchTimeStr,
      nextMarketOpenText = session.nextOpenDescription,
      sessionReason = session.reason
    )

    // Signal WebView to execute partial refresh if active
    _webRefreshTriggerCount.value = _webRefreshTriggerCount.value + 1

    // 1. Evaluate local price alerts against latest prices
    repository.refreshLiveTicks()

    // 2. Concurrently fetch live NSE/BSE batch quotes, indices & Atlas #488230 sync in parallel
    //    so blocked Chartink endpoints never stall fast live data refresh.
    val forceLiveBypass = isManual || _refreshIntervalSec.value <= 25
    viewModelScope.launch(Dispatchers.IO) {
      val startTime = System.currentTimeMillis()
      var fetchedCount = 0
      try {
        coroutineScope {
          val activeDash = currentDashboard.value ?: dashboards.value.find { it.id == "488230" }
          val atlasSymbols = activeDash?.scanners?.flatMap { it.stockSymbols }?.distinct() ?: emptyList()
          val allBatchSymbols = (atlasSymbols + repository.watchlistSymbols.value + repository.stocks.value.map { it.symbol })
            .map { it.trim().uppercase(Locale.US) }
            .filter { it.isNotBlank() }
            .distinct()
            .take(60)

          val indicesDeferred = async {
            try {
              networkClient.fetchMarketIndices(forceRefresh = forceLiveBypass)
            } catch (_: Exception) {
              emptyList()
            }
          }

          val quotesDeferred = async {
            if (allBatchSymbols.isNotEmpty()) {
              try {
                repository.fetchAndApplyBatchQuotes(allBatchSymbols, forceRefresh = forceLiveBypass)
              } catch (_: Exception) {
                emptyMap()
              }
            } else {
              emptyMap()
            }
          }

          val atlasSyncDeferred = async {
            val targetDashId = activeDash?.id ?: "488230"
            try {
              repository.syncWithChartinkProRealtime(targetDashId, forceRefresh = forceLiveBypass)
            } catch (_: Exception) {
              false
            }
          }

          val quoteResult = quotesDeferred.await()
          fetchedCount = quoteResult.size
          if (allBatchSymbols.isNotEmpty()) {
            viewModelScope.launch(Dispatchers.IO) {
              try {
                repository.fetchAndApplyBatchFundamentals(allBatchSymbols)
              } catch (_: Exception) {
              }
            }
          }

          val liveIndices = indicesDeferred.await()
          if (liveIndices.isNotEmpty()) {
            _marketIndices.value = liveIndices
          }
          atlasSyncDeferred.await()
        }
      } catch (_: Exception) {
      } finally {
        val latencyMs = System.currentTimeMillis() - startTime
        val completedAt = System.currentTimeMillis()
        withContext(Dispatchers.Main) {
          _selectedStock.value?.let { current ->
            repository.getStockBySymbol(current.symbol)?.let { updated ->
              _selectedStock.value = updated
            }
            loadCandles(current.symbol, _selectedTimeframe.value, forceRefresh = isManual)
            if (fetchedCount > 0) {
              _stockDetailLastUpdatedMillis.value = completedAt
            }
          }

          _showMpCandleChartForStock.value?.let { current ->
            repository.getStockBySymbol(current.symbol)?.let { updated ->
              _showMpCandleChartForStock.value = updated
            }
            loadCandles(current.symbol, _selectedTimeframe.value, forceRefresh = isManual)
          }

          _isRefreshUpdating.value = false
          val afterSession = com.example.util.MarketHoursUtil.evaluateMarketSession()
          val prefix = if (afterSession.isOpen) "NSE/BSE LIVE" else "MARKET CLOSED • Exchange Data"
          val countInfo = if (fetchedCount > 0) " • $fetchedCount quotes" else ""
          val completedTimeStr = "${istFormat.format(Date(completedAt))} IST"
          _lastUpdatedTime.value = "$prefix • Synced $completedTimeStr (${latencyMs}ms$countInfo)"
          _marketDataTelemetry.value = _marketDataTelemetry.value.copy(
            marketStatus = if (afterSession.isOpen) "OPEN" else "CLOSED • Last Exchange Close",
            isMarketOpen = afterSession.isOpen,
            refreshState = com.example.util.DashboardRefreshState.UPDATED_JUST_NOW,
            dataStatus = if (afterSession.isOpen) {
              com.example.util.ActualMarketDataStatus.REAL_TIME
            } else {
              com.example.util.ActualMarketDataStatus.MARKET_CLOSED
            },
            exchangeDataTime = completedTimeStr,
            lastFetchTime = completedTimeStr,
            actualDelaySeconds = (latencyMs / 1000L).coerceAtLeast(0L),
            actualDelayFormatted = "${latencyMs}ms latency (Live NSE/BSE)",
            dataProvider = "NSE/BSE Live Exchange Feed",
            nextMarketOpenText = afterSession.nextOpenDescription,
            sessionReason = afterSession.reason,
            dataTimestampMillis = if (fetchedCount > 0) completedAt else _marketDataTelemetry.value.dataTimestampMillis.takeIf { it > 0L } ?: completedAt
          )
        }
      }
    }
  }

  /**
   * Called by the WebView bridge or API client when actual exchange data timestamp and delay status
   * are inspected from the page/API response.
   */
  fun onWebDataTelemetryReported(
    isProviderFlaggedDelayed: Boolean,
    exchangeTimeRaw: String,
    providerName: String,
    subscriptionBannerText: String?,
    hasFetchFailed: Boolean,
    nowMillis: Long = System.currentTimeMillis()
  ) {
    val session = com.example.util.MarketHoursUtil.evaluateMarketSession(nowMillis)
    val istFormat = SimpleDateFormat("hh:mm:ss a", Locale.US).apply {
      timeZone = com.example.util.MarketHoursUtil.IST_TIME_ZONE
    }
    val fetchTimeStr = "${istFormat.format(Date(nowMillis))} IST"

    val measuredDelaySec = com.example.util.MarketHoursUtil.calculateDataDelayFromTimeString(
      exchangeTimeStr = exchangeTimeRaw,
      nowMillis = nowMillis
    ) ?: if (isProviderFlaggedDelayed) 300L else 0L

    val resolvedDataStatus = com.example.util.MarketHoursUtil.resolveActualDataStatus(
      isMarketOpen = session.isOpen,
      hasFetchFailed = hasFetchFailed,
      isProviderFlaggedDelayed = isProviderFlaggedDelayed,
      delaySeconds = measuredDelaySec
    )

    val formattedExchangeTime = if (exchangeTimeRaw.isNotBlank()) {
      if (exchangeTimeRaw.uppercase().contains("IST")) exchangeTimeRaw else "$exchangeTimeRaw IST"
    } else {
      fetchTimeStr
    }

    val delayText = when {
      !session.isOpen -> "Session Closed (${session.reason})"
      hasFetchFailed -> "Fetch Failed"
      measuredDelaySec > 0L -> com.example.util.MarketHoursUtil.formatDelayDuration(measuredDelaySec)
      isProviderFlaggedDelayed -> "Delayed (Chartink Free Feed)"
      else -> "≤ 15 seconds (Live)"
    }

    val refreshState = when {
      hasFetchFailed -> com.example.util.DashboardRefreshState.REFRESH_FAILED
      !session.isOpen -> com.example.util.DashboardRefreshState.MARKET_CLOSED
      _isRefreshUpdating.value -> com.example.util.DashboardRefreshState.UPDATING
      else -> com.example.util.DashboardRefreshState.UPDATED_60S
    }

    if (hasFetchFailed) {
      _refreshWarning.value = "Refresh failed"
    }

    val incomingDataTimestampMillis = if (hasFetchFailed) {
      0L
    } else {
      (nowMillis - (measuredDelaySec * 1000L)).coerceAtLeast(1L)
    }

    _marketDataTelemetry.value = com.example.util.MarketDataTelemetry(
      marketStatus = session.statusLabel,
      isMarketOpen = session.isOpen,
      refreshState = refreshState,
      dataStatus = resolvedDataStatus,
      exchangeDataTime = formattedExchangeTime,
      lastFetchTime = fetchTimeStr,
      actualDelaySeconds = measuredDelaySec,
      actualDelayFormatted = delayText,
      dataProvider = providerName,
      nextMarketOpenText = session.nextOpenDescription,
      sessionReason = session.reason,
      subscriptionNote = subscriptionBannerText?.takeIf { it.isNotBlank() },
      dataTimestampMillis = incomingDataTimestampMillis
    )
  }

  internal fun buildBatchQuotesJson(
    symbols: List<String>,
    quotesMap: Map<String, com.example.data.network.RealtimeStockQuoteDto>
  ): String {
    val out = JSONObject()
    val distinctSyms = symbols.map { networkClient.normalizeSymbol(it) }.filter { it.isNotBlank() }.distinct()
    for (sym in distinctSyms) {
      val stock = repository.getStockBySymbol(sym)
      val q = quotesMap[sym] ?: networkClient.getCachedQuote(sym, maxAgeMs = 300_000L)
      if (q == null && stock == null) continue

      val vol = q?.volume ?: stock?.volume ?: 0L
      val avgVol = q?.avgVolume?.takeIf { it > 0L } ?: stock?.avgVolume?.takeIf { it > 0L } ?: 0L
      val rVolVal = q?.rVol?.takeIf { it > 0.0 } ?: stock?.rVol ?: 1.0
      val volChgPct: Any = when {
        avgVol > 0L && vol > 0L -> ((vol - avgVol).toDouble() / avgVol.toDouble()) * 100.0
        rVolVal > 0.0 && rVolVal != 1.0 -> (rVolVal - 1.0) * 100.0
        else -> JSONObject.NULL
      }

      val effectiveFund = stock?.fundamentals?.takeIf { it.isVerified }
        ?: com.example.data.network.FinancialFundamentalService.getCachedVerifiedFundamentals(sym)
      val breakdown = effectiveFund?.growthBreakdown.orEmpty()
      val computedScore = if (effectiveFund?.isVerified == true && breakdown.isNotEmpty()) {
        com.example.util.FinancialCalculationUtil.calculateSixteenPointGrowthScore(breakdown)
      } else {
        null
      }
      val isVerifiedFs = computedScore != null && !computedScore.isAllNa
      val fsScoreVal: Int? = when {
        isVerifiedFs -> computedScore!!.totalScore
        effectiveFund?.isVerified == true && (effectiveFund.overallScore ?: -1) in 0..16 -> effectiveFund.overallScore
        else -> null
      }
      val fsVerified = fsScoreVal != null
      val fsPctVal: Double? = when {
        isVerifiedFs -> computedScore!!.percentage
        fsScoreVal != null -> kotlin.math.round((fsScoreVal / 16.0) * 1000.0) / 10.0
        else -> null
      }
      val fsRatingVal = when {
        isVerifiedFs -> computedScore!!.rating
        fsPctVal != null -> when {
          fsPctVal >= 75.0 -> "Strong"
          fsPctVal >= 56.0 -> "Good"
          fsPctVal >= 37.5 -> "Average"
          else -> "Weak"
        }
        else -> "N/A"
      }

      val resolvedPrice = q?.price?.takeIf { it > 0.0 } ?: stock?.price ?: 0.0
      val high52WVal = q?.high52W?.takeIf { it > 0.0 } ?: stock?.high52W?.takeIf { it > 0.0 } ?: 0.0
      val low52WVal = q?.low52W?.takeIf { it > 0.0 } ?: stock?.low52W?.takeIf { it > 0.0 } ?: 0.0
      val hPct52: Any = com.example.util.FinancialCalculationUtil.calculateDownFrom52WHighPct(resolvedPrice, high52WVal)
        ?: q?.highPct?.takeIf { it != 0.0 }
        ?: JSONObject.NULL
      val lPct52: Any = com.example.util.FinancialCalculationUtil.calculateUpFrom52WLowPct(resolvedPrice, low52WVal)
        ?: q?.low52WPct?.takeIf { it != 0.0 }
        ?: JSONObject.NULL

      val item = JSONObject().apply {
        put("symbol", sym)
        put("name", q?.name ?: stock?.name ?: sym)
        put("price", resolvedPrice)
        put("prevClose", q?.prevClose ?: stock?.prevClose ?: 0.0)
        put("change", q?.change ?: stock?.change ?: 0.0)
        put("perChg", q?.changePercent ?: stock?.changePercent ?: 0.0)
        put("highPct", hPct52)
        put("hPct", hPct52)
        put("dayHighPct", q?.dayHighPct ?: 0.0)
        put("lowPct", q?.lowPct ?: 0.0)
        put("low52WPct", lPct52)
        put("lPct", lPct52)
        put("volume", vol)
        put("rVol", rVolVal)
        put("volChgPct", volChgPct)
        put("dayHigh", q?.dayHigh ?: stock?.dayHigh ?: 0.0)
        put("dayLow", q?.dayLow ?: stock?.dayLow ?: 0.0)
        put("high52W", high52WVal)
        put("low52W", low52WVal)
        put("ts", (stock?.technicalRating ?: "").uppercase(Locale.US))
        put("fsVerified", fsVerified)
        put("fsScore", fsScoreVal ?: JSONObject.NULL)
        put("fsPct", fsPctVal ?: JSONObject.NULL)
        put("fsRating", fsRatingVal)
      }
      out.put(sym, item)
    }
    return if (out.length() > 0) out.toString() else ""
  }

  /**
   * Fetches real NSE/BSE quotes for visible Screener & Atlas table rows in parallel and returns
   * a JSON map (including P%, V%, TS, and verified 16-point FS), then asynchronously fetches and
   * pushes verified Fundamental Growth Scores as they arrive.
   */
  fun requestBatchTableQuotes(symbolsJson: String, onResultJson: (String) -> Unit) {
    viewModelScope.launch {
      val parsedPair = withContext(Dispatchers.IO) {
        try {
          val symbols = com.example.data.network.ChartinkDataParserService.parseSymbolJsonArray(symbolsJson)
          if (symbols.isEmpty()) return@withContext null
          val quotesMap = repository.fetchAndApplyBatchQuotes(symbols)
          val initialJson = buildBatchQuotesJson(symbols, quotesMap)
          Triple(symbols, quotesMap, initialJson)
        } catch (_: Exception) {
          null
        }
      } ?: return@launch

      val (symbols, quotesMap, initialJson) = parsedPair
      if (initialJson.isNotBlank()) {
        onResultJson(initialJson)
      }

      val updatedFsJson = withContext(Dispatchers.IO) {
        try {
          repository.fetchAndApplyBatchFundamentals(symbols)
          buildBatchQuotesJson(symbols, quotesMap)
        } catch (_: Exception) {
          ""
        }
      }
      if (updatedFsJson.isNotBlank()) {
        onResultJson(updatedFsJson)
      }
    }
  }

  fun onStockClickedFromWeb(
    symbol: String,
    name: String,
    priceStr: String,
    perChgStr: String,
    volumeStr: String,
    extraColsJson: String
  ) {
    val extraMap = parseExtraCols(extraColsJson)

    var cleanPrice = parseCleanDouble(priceStr) ?: 0.0
    if (cleanPrice <= 0.0) {
      cleanPrice = extraMap.entries.firstOrNull { (k, _) ->
        val kl = k.trim().lowercase()
        kl == "price" || kl == "close" || kl == "ltp" || kl == "cmp"
      }?.value?.let { parseCleanDouble(it) } ?: 0.0
    }

    var rawChg = parseCleanDouble(perChgStr) ?: 0.0
    if (rawChg == 0.0) {
      rawChg = extraMap.entries.firstOrNull { (k, _) ->
        val kl = k.trim().lowercase()
        kl == "d%" || kl == "d %" || kl == "% chg" || kl == "% change" ||
          kl == "per chg" || kl == "chg %" || kl == "change %" || kl == "daily %"
      }?.value?.let { parseCleanDouble(it) } ?: 0.0
    }

    // Accept realistic daily NSE/BSE percentage moves up to ±25% even when Atlas table has no Price column
    val cleanChg = if (rawChg != 0.0 && abs(rawChg) <= 25.0) {
      rawChg
    } else {
      0.0
    }

    var cleanVol = parseVolume(volumeStr)
    if (cleanVol <= 0L) {
      val extraVolStr = extraMap.entries.firstOrNull { (k, _) ->
        val kl = k.trim().lowercase()
        kl == "volume" || kl == "vol"
      }?.value.orEmpty()
      cleanVol = parseVolume(extraVolStr)
    }

    val stock = repository.getOrUpdateStockFromChartink(
      symbol = symbol,
      name = name,
      price = cleanPrice,
      changePercent = cleanChg,
      volume = cleanVol,
      extraIndicators = extraMap
    )
    selectStock(stock)
  }

  private fun parseCleanDouble(raw: String?): Double? {
    return com.example.data.network.ChartinkDataParserService.parseCleanDouble(raw)
  }

  private fun recordSelectedSymbol(symbol: String, exchange: String = "NSE") {
    val cleanSym = symbol.trim().uppercase()
    if (cleanSym.isBlank()) return
    val cleanExch = if (exchange.equals("BSE", ignoreCase = true)) "BSE" else "NSE"
    _lastSelectedStockSymbol.value = cleanSym
    _lastSelectedStockExchange.value = cleanExch
    appContext?.getSharedPreferences("chartink_last_symbol_prefs", android.content.Context.MODE_PRIVATE)
      ?.edit()
      ?.putString("last_symbol", cleanSym)
      ?.putString("last_exchange", cleanExch)
      ?.apply()
  }

  private fun refreshStockRealtimeQuote(symbol: String, forceRefresh: Boolean = false) {
    val cleanSym = symbol.trim().uppercase()
    if (cleanSym.isBlank()) return
    viewModelScope.launch {
      val liveStock = repository.fetchAndApplyRealtimeQuote(cleanSym, forceRefresh = forceRefresh) ?: return@launch
      val updatedNow = System.currentTimeMillis()
      if (_quickAnalysisStock.value?.symbol.equals(cleanSym, ignoreCase = true)) {
        _quickAnalysisStock.value = liveStock
      }
      if (_showMpCandleChartForStock.value?.symbol.equals(cleanSym, ignoreCase = true)) {
        _showMpCandleChartForStock.value = liveStock
      }
      if (_selectedStock.value?.symbol.equals(cleanSym, ignoreCase = true)) {
        _selectedStock.value = liveStock
        _stockDetailLastUpdatedMillis.value = updatedNow
        loadCandles(cleanSym, _selectedTimeframe.value, forceRefresh = forceRefresh)
        loadTtmCandles(cleanSym, forceRefresh = forceRefresh)
      }
    }
  }

  fun refreshSelectedStockDetail() {
    val active = _selectedStock.value ?: return
    if (_isRefreshingStockDetail.value) return
    val cleanSym = active.symbol.trim().uppercase()
    val tf = _selectedTimeframe.value
    _isRefreshingStockDetail.value = true
    viewModelScope.launch {
      try {
        coroutineScope {
          val quoteDeferred = async(Dispatchers.IO) {
            runCatching { repository.fetchAndApplyRealtimeQuote(cleanSym, forceRefresh = true) }.getOrNull()
          }
          val candlesDeferred = async(Dispatchers.IO) {
            runCatching { repository.fetchAndCacheTimeframeCandles(cleanSym, tf, forceRefresh = true) }.getOrDefault(emptyList())
          }
          val ttmDeferred = async(Dispatchers.IO) {
            runCatching { repository.fetchAndCacheTtmCandles(cleanSym, forceRefresh = true) }.getOrDefault(emptyList())
          }

          val liveStock = quoteDeferred.await()
          val freshCandles = candlesDeferred.await()
          val freshTtm = ttmDeferred.await()

          if (_selectedStock.value?.symbol.equals(cleanSym, ignoreCase = true)) {
            if (liveStock != null) {
              _selectedStock.value = liveStock
            }
            if (freshCandles.isNotEmpty() && _selectedTimeframe.value.equals(tf, ignoreCase = true)) {
              _candles.value = freshCandles
              _candlesError.value = null
            }
            if (freshTtm.isNotEmpty()) {
              _ttmCandles.value = freshTtm
            }
            _stockDetailLastUpdatedMillis.value = System.currentTimeMillis()
          }
        }
        val currentSentiment = _newsSentimentState.value
        if (currentSentiment is NewsSentimentUiState.Error || currentSentiment is NewsSentimentUiState.Idle) {
          loadSelectedStockSentiment(active.symbol, active.name, forceRefresh = true)
        }
      } finally {
        _isRefreshingStockDetail.value = false
      }
    }
  }

  fun openQuickAnalysis(stock: Stock) {
    recordSelectedSymbol(stock.symbol, stock.exchange)
    _quickAnalysisStock.value = stock
    loadTtmCandles(stock.symbol)
    refreshStockRealtimeQuote(stock.symbol)
  }

  fun openQuickAnalysisBySymbol(symbol: String) {
    val stock = repository.getStockBySymbol(symbol)
      ?: repository.getOrUpdateStockFromChartink(symbol = symbol)
    recordSelectedSymbol(stock.symbol, stock.exchange)
    _quickAnalysisStock.value = stock
    loadTtmCandles(stock.symbol)
    refreshStockRealtimeQuote(symbol)
  }

  fun closeQuickAnalysis() {
    _quickAnalysisStock.value = null
  }

  fun openMpCandleDialog(stock: Stock) {
    recordSelectedSymbol(stock.symbol, stock.exchange)
    _showMpCandleChartForStock.value = stock
    loadCandles(stock.symbol, _selectedTimeframe.value)
    refreshStockRealtimeQuote(stock.symbol)
  }

  fun closeMpCandleDialog() {
    _showMpCandleChartForStock.value = null
  }

  fun setChartTab(tab: String) {
    _selectedChartTab.value = tab
  }

  fun manualAtlasBatchSync() {
    triggerAutoRefreshTick(isManual = true)
  }

  val defaultScreenerId: StateFlow<String?> = repository.defaultScreenerId
  val savedScannerVersions: StateFlow<Map<String, List<ScannerCustomVersion>>> = repository.savedScannerVersions

  private val _editingScanner = MutableStateFlow<Scanner?>(null)
  val editingScanner: StateFlow<Scanner?> = _editingScanner.asStateFlow()

  fun openEditScanner(scanner: Scanner) {
    _editingScanner.value = scanner
  }

  fun closeEditScanner() {
    _editingScanner.value = null
  }

  fun getBaselineScanner(scannerId: String): Scanner? {
    return repository.getBaselineScanner(scannerId)
  }

  fun saveEditedScanner(scanner: Scanner, setAsDefault: Boolean) {
    saveCustomizedScanner(scanner, setAsDefault)
    _editingScanner.value = null
  }

  fun saveCustomizedScanner(scanner: Scanner, setAsDefault: Boolean = false) {
    val saved = repository.customizeScannerInDashboard(scanner, setAsDefault = setAsDefault)
    refreshScannerLiveResults(saved)
    pushCustomScannerToCloud(saved, isDefaultOverride = setAsDefault || (defaultScreenerId.value == saved.id))
    if (setAsDefault) {
      pushProfileToCloud(defaultIdOverride = saved.id)
    }
  }

  fun saveScannerCustomVersion(scanner: Scanner, versionName: String) {
    repository.saveScannerCustomVersion(scanner, versionName)
    val latest = repository.getCustomizedScannersSnapshot()[scanner.id] ?: scanner
    pushCustomScannerToCloud(latest)
  }

  fun restoreScannerCustomVersion(scannerId: String, versionId: String) {
    val restored = repository.restoreScannerCustomVersion(scannerId, versionId) ?: return
    refreshScannerLiveResults(restored)
    pushCustomScannerToCloud(restored)
  }

  fun deleteScannerCustomVersion(scannerId: String, versionId: String) {
    repository.deleteScannerCustomVersion(scannerId, versionId)
    val target = repository.getCustomizedScannersSnapshot()[scannerId] ?: repository.getBaselineScanner(scannerId)
    if (target != null) {
      pushCustomScannerToCloud(target)
    }
  }

  fun restoreScannerToDefault(scannerId: String) {
    val baseline = repository.restoreScannerToDefault(scannerId) ?: return
    refreshScannerLiveResults(baseline)
    val user = firebaseUser.value
    val repo = firestoreRepo
    if (user != null && repo != null) {
      viewModelScope.launch {
        try {
          val versionsJson = repository.serializeScannerVersionsJson(scannerId)
          if (versionsJson.isBlank()) {
            repo.deleteCustomScanner(scannerId)
          } else {
            repo.saveCustomScanner(
              scannerId = baseline.id,
              title = baseline.title,
              description = baseline.description,
              chartinkQuery = baseline.chartinkQuery,
              timeframe = baseline.timeframe,
              category = baseline.category,
              isPinned = false,
              isCustomized = false,
              isDefault = defaultScreenerId.value == baseline.id,
              matchAll = baseline.matchAll,
              optionalColumns = baseline.optionalColumns,
              versionHistoryJson = versionsJson
            )
          }
          _cloudSyncError.value = null
          _isCloudSynced.value = true
        } catch (e: CancellationException) {
          throw e
        } catch (e: Exception) {
          val root = unwrapFirestoreError(e) ?: e
          _cloudSyncError.value = root.localizedMessage ?: "Failed to sync scanner reset"
        }
      }
    }
  }

  private fun refreshScannerLiveResults(scanner: Scanner) {
    val dashId = currentDashboard.value?.id ?: "488230"
    viewModelScope.launch(Dispatchers.IO) {
      try {
        val liveDtos = networkClient.executeLiveScan(scanner.chartinkQuery, dashId)
        if (!liveDtos.isNullOrEmpty()) {
          repository.mergeLiveScannedStocks(liveDtos, scanner.id, scanner.title)
          val syms = liveDtos.map { it.symbol.uppercase(Locale.US) }.distinct().take(30)
          if (syms.isNotEmpty()) {
            repository.fetchAndApplyBatchQuotes(syms)
            repository.fetchAndApplyBatchFundamentals(syms)
          }
        }
      } catch (_: Exception) {
      }
    }
  }

  fun setDefaultScreener(scannerId: String) {
    repository.setDefaultScreener(scannerId)
    pushProfileToCloud(defaultIdOverride = scannerId)
    val target = repository.getCustomizedScannersSnapshot()[scannerId]
      ?: currentDashboard.value?.scanners?.find { it.id == scannerId }
    if (target != null) {
      pushCustomScannerToCloud(target, isDefaultOverride = true)
    }
  }

  fun saveCustomScreenerAndSetDefault(screener: SavedScreener, setAsDefault: Boolean) {
    repository.saveCustomScreenerAndSetDefault(screener, setAsDefault)
    val user = firebaseUser.value
    val repo = firestoreRepo
    if (user != null && repo != null) {
      viewModelScope.launch {
        try {
          repo.saveCustomScanner(
            scannerId = screener.id,
            title = screener.name,
            description = "Custom Screener (${screener.segment})",
            chartinkQuery = screener.buildFullChartinkQuery(),
            timeframe = screener.clauses.firstOrNull()?.timeframe ?: "15 min",
            category = "Custom Pro",
            isPinned = setAsDefault,
            isCustomized = true,
            isDefault = setAsDefault,
            matchAll = screener.matchAll
          )
          if (setAsDefault) {
            repo.saveUserProfile(
              displayName = user.displayName.orEmpty(),
              email = user.email.orEmpty(),
              selectedDashboardId = currentDashboard.value?.id ?: "488230",
              refreshIntervalSec = _refreshIntervalSec.value,
              defaultScreenerId = screener.id
            )
          }
          _cloudSyncError.value = null
          _isCloudSynced.value = true
        } catch (e: CancellationException) {
          throw e
        } catch (e: Exception) {
          val root = unwrapFirestoreError(e) ?: e
          _cloudSyncError.value = root.localizedMessage ?: "Failed to sync custom screener"
        }
      }
    }
  }

  fun setRefreshUpdating(isUpdating: Boolean, warning: String? = null) {
    _isRefreshUpdating.value = isUpdating
    _refreshWarning.value = warning
  }

  fun clearSelectedStock() {
    sentimentLoadJob?.cancel()
    stockAiLoadJob?.cancel()
    _selectedStock.value = null
    _isViewingStockDetail.value = false
    _newsSentimentState.value = NewsSentimentUiState.Idle
    _selectedStockAiState.value = AiStockUiState.Idle
  }

  private fun parseVolume(str: String): Long {
    return com.example.data.network.ChartinkDataParserService.parseVolume(str)
  }

  private fun parseExtraCols(json: String): Map<String, String> {
    return com.example.data.network.ChartinkDataParserService.parseExtraColumnsJson(json)
  }

  fun selectStock(stock: Stock) {
    val previousSym = _selectedStock.value?.symbol
    recordSelectedSymbol(stock.symbol, stock.exchange)
    _selectedStock.value = stock
    _isViewingStockDetail.value = true
    if (!previousSym.equals(stock.symbol, ignoreCase = true)) {
      stockAiLoadJob?.cancel()
      _selectedStockAiState.value = AiStockUiState.Idle
      _newsSentimentState.value = NewsSentimentUiState.Loading
    }
    loadCandles(stock.symbol, _selectedTimeframe.value)
    loadTtmCandles(stock.symbol)
    refreshStockRealtimeQuote(stock.symbol)
    loadSelectedStockSentiment(stock.symbol, stock.name, forceRefresh = false)
  }

  fun refreshSelectedStockSentiment(forceRefresh: Boolean = true) {
    val active = _selectedStock.value ?: return
    loadSelectedStockSentiment(active.symbol, active.name, forceRefresh = forceRefresh)
  }

  private fun loadSelectedStockSentiment(
    symbol: String,
    companyName: String,
    forceRefresh: Boolean
  ) {
    val cleanSym = symbol.trim().uppercase()
    if (cleanSym.isBlank()) return
    sentimentLoadJob?.cancel()
    _newsSentimentState.value = NewsSentimentUiState.Loading
    sentimentLoadJob = viewModelScope.launch {
      val state = try {
        newsSentimentRepository.fetchStockNewsSentiment(
          symbol = cleanSym,
          companyName = companyName,
          forceRefresh = forceRefresh
        )
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        NewsSentimentUiState.Error(e.localizedMessage ?: "Unable to fetch news sentiment.")
      }
      val activeSym = _selectedStock.value?.symbol
      if (activeSym == null || activeSym.equals(cleanSym, ignoreCase = true)) {
        _newsSentimentState.value = state
      }
    }
  }

  fun analyzeSelectedStockWithAi(stock: Stock) {
    if (_selectedStockAiState.value is AiStockUiState.Loading) return
    stockAiLoadJob?.cancel()
    val targetSym = stock.symbol
    _selectedStockAiState.value = AiStockUiState.Loading
    stockAiLoadJob = viewModelScope.launch {
      val result = aiService.analyzeChartinkStock(stock)
      val activeSym = _selectedStock.value?.symbol
      if (activeSym != null && !activeSym.equals(targetSym, ignoreCase = true)) {
        return@launch
      }
      result.fold(
        onSuccess = { analysis ->
          _selectedStockAiState.value = AiStockUiState.Success(analysis)
        },
        onFailure = { error ->
          _selectedStockAiState.value = AiStockUiState.Error(
            error.localizedMessage ?: "Unable to generate AI stock insights."
          )
        }
      )
    }
  }

  fun selectStockBySymbol(
    symbol: String,
    fallbackName: String = "",
    fallbackPrice: Double = 0.0,
    fallbackChangePercent: Double = 0.0
  ) {
    val cleanSym = symbol.trim().uppercase().removeSuffix(".NS").removeSuffix(".BO")
    val stock = repository.getStockBySymbol(cleanSym)
      ?: repository.getOrUpdateStockFromChartink(
        symbol = cleanSym,
        name = fallbackName,
        price = fallbackPrice,
        changePercent = fallbackChangePercent
      )
    selectStock(stock)
  }

  fun setTimeframe(tf: String) {
    _selectedTimeframe.value = tf
    val activeSym = _selectedStock.value?.symbol ?: _showMpCandleChartForStock.value?.symbol
    if (activeSym != null) {
      loadCandles(activeSym, tf)
    }
  }

  fun toggleOverlay(overlay: String) {
    val current = _activeOverlays.value.toMutableSet()
    if (current.contains(overlay)) {
      current.remove(overlay)
    } else {
      current.add(overlay)
    }
    _activeOverlays.value = current
  }

  fun setDrawingTool(tool: com.example.ui.components.ChartDrawingTool) {
    _activeDrawingTool.value = tool
  }

  fun annotationKey(symbol: String, timeframe: String): String {
    return "${symbol.trim().uppercase()}_${timeframe.trim().uppercase()}"
  }

  fun addChartAnnotation(
    symbol: String,
    timeframe: String,
    annotation: com.example.ui.components.ChartAnnotation
  ) {
    val key = annotationKey(symbol, timeframe)
    val currentMap = _chartAnnotations.value.toMutableMap()
    val updated = currentMap[key].orEmpty() + annotation
    currentMap[key] = updated
    _chartAnnotations.value = currentMap
  }

  fun undoChartAnnotation(symbol: String, timeframe: String) {
    val key = annotationKey(symbol, timeframe)
    val currentMap = _chartAnnotations.value.toMutableMap()
    val list = currentMap[key].orEmpty()
    if (list.isNotEmpty()) {
      currentMap[key] = list.dropLast(1)
      _chartAnnotations.value = currentMap
    }
  }

  fun clearChartAnnotations(symbol: String, timeframe: String) {
    val key = annotationKey(symbol, timeframe)
    val currentMap = _chartAnnotations.value.toMutableMap()
    currentMap.remove(key)
    _chartAnnotations.value = currentMap
  }

  fun setSearchQuery(query: String) {
    _searchQuery.value = query
  }

  fun setSelectedCategory(cat: String) {
    _selectedCategory.value = cat
  }

  /**
   * Called by the unified shell when the user changes tabs.
   * Chartink network polling is suspended on Grow, Portfolio and Watchlist to avoid competing
   * with those screens for CPU, memory and network. Grow code/services remain unchanged.
   */
  fun setAtlasTabActive(active: Boolean) {
    val wasActive = _isAtlasTabActive.value
    _isAtlasTabActive.value = active
    if (active && !wasActive) {
      _refreshCountdown.value = _refreshIntervalSec.value
      triggerAutoRefreshTick(isManual = false)
    }
  }

  fun toggleAutoRefresh() {
    _isAutoRefresh.value = !_isAutoRefresh.value
    if (_isAutoRefresh.value) {
      _refreshCountdown.value = _refreshIntervalSec.value
    }
  }

  fun setRefreshIntervalSec(seconds: Int) {
    val clamped = seconds.coerceIn(60, 3600)
    _refreshIntervalSec.value = clamped
    _refreshCountdown.value = clamped
    appContext?.getSharedPreferences("chartink_last_symbol_prefs", android.content.Context.MODE_PRIVATE)
      ?.edit()
      ?.putInt("refresh_interval_sec", clamped)
      ?.apply()
    pushProfileToCloud()
  }

  fun setCloudSyncEnabled(enabled: Boolean) {
    _isCloudSyncEnabled.value = enabled
    if (!enabled) {
      stopCloudSync()
    } else {
      val user = firebaseUser.value ?: authManager?.currentUser?.value
      if (user != null) {
        startCloudSync(user)
      }
    }
  }

  fun onChartinkWebLoginCompleted(cookieHeader: String?) {
    networkClient.syncWebSessionCookies(cookieHeader)
    triggerAutoRefreshTick(isManual = true)
  }

  fun onChartinkWebLoggedOut() {
    networkClient.clearWebSessionCookies()
    triggerAutoRefreshTick(isManual = true)
  }

  fun exportChartinkSettingsJson(): String {
    val root = JSONObject()
    root.put("platform", "CHARTINK")
    root.put("version", 1)
    root.put("selectedDashboardId", currentDashboard.value?.id ?: "488230")
    root.put("refreshIntervalSec", _refreshIntervalSec.value)
    root.put("defaultScreenerId", defaultScreenerId.value.orEmpty())

    val watchlistArr = JSONArray()
    repository.watchlistSymbols.value.forEach { watchlistArr.put(it) }
    root.put("watchlist", watchlistArr)

    val scannersArr = JSONArray()
    for (cs in buildLocalCustomScannersForCloud()) {
      val obj = JSONObject()
      obj.put("scannerId", cs.scannerId)
      obj.put("title", cs.title)
      obj.put("description", cs.description)
      obj.put("chartinkQuery", cs.chartinkQuery)
      obj.put("timeframe", cs.timeframe)
      obj.put("category", cs.category)
      obj.put("isPinned", cs.isPinned)
      obj.put("isCustomized", cs.isCustomized)
      obj.put("isDefault", cs.isDefault)
      obj.put("matchAll", cs.matchAll)
      obj.put("versionHistoryJson", cs.versionHistoryJson)
      val colsArr = JSONArray()
      cs.optionalColumns.forEach { colsArr.put(it) }
      obj.put("optionalColumns", colsArr)
      scannersArr.put(obj)
    }
    root.put("customScanners", scannersArr)
    return root.toString()
  }

  fun importChartinkSettingsJson(rawJson: String): Result<String> {
    return runCatching {
      val root = JSONObject(rawJson.trim())
      val platform = root.optString("platform", "")
      if (platform.isNotBlank() && !platform.equals("CHARTINK", ignoreCase = true)) {
        throw IllegalArgumentException("This backup belongs to $platform, not Chartink Screener.")
      }
      val refreshSec = root.optInt("refreshIntervalSec", _refreshIntervalSec.value).coerceIn(60, 3600)
      val defId = root.optString("defaultScreenerId", "").trim()
      val scannersArr = root.optJSONArray("customScanners") ?: JSONArray()
      val parsedScanners = mutableListOf<UserCustomScanner>()
      for (i in 0 until scannersArr.length()) {
        val obj = scannersArr.optJSONObject(i) ?: continue
        val sid = obj.optString("scannerId", "").trim()
        if (sid.isBlank()) continue
        val colsArr = obj.optJSONArray("optionalColumns") ?: JSONArray()
        val cols = (0 until colsArr.length()).mapNotNull { idx -> colsArr.optString(idx).takeIf { it.isNotBlank() } }
        parsedScanners.add(
          UserCustomScanner(
            scannerId = sid,
            title = obj.optString("title", "Custom Screener"),
            description = obj.optString("description", ""),
            chartinkQuery = obj.optString("chartinkQuery", ""),
            timeframe = obj.optString("timeframe", "5 min"),
            category = obj.optString("category", "Custom Pro"),
            isPinned = obj.optBoolean("isPinned", false),
            isCustomized = obj.optBoolean("isCustomized", true),
            isDefault = obj.optBoolean("isDefault", false),
            matchAll = obj.optBoolean("matchAll", true),
            optionalColumns = cols,
            versionHistoryJson = obj.optString("versionHistoryJson", "")
          )
        )
      }

      val wlArr = root.optJSONArray("watchlist") ?: JSONArray()
      val wlSymbols = (0 until wlArr.length())
        .mapNotNull { idx -> wlArr.optString(idx).trim().uppercase().takeIf { it.isNotBlank() } }
        .toSet()

      setRefreshIntervalSec(refreshSec)
      if (defId.isNotBlank()) {
        repository.setDefaultScreener(defId)
      }
      if (parsedScanners.isNotEmpty()) {
        repository.applyCloudCustomScanners(parsedScanners, defId.ifBlank { null })
      }
      if (wlSymbols.isNotEmpty()) {
        repository.replaceWatchlistFromCloud(wlSymbols)
      }
      if (_isCloudSyncEnabled.value && firebaseUser.value != null) {
        retryCloudSync()
      }
      "Restored ${parsedScanners.size} Chartink scanner(s), ${wlSymbols.size} watchlist symbol(s), and ${refreshSec}s refresh."
    }
  }

  fun setLiveWebViewMode(enabled: Boolean) {
    _isLiveWebViewMode.value = enabled
  }

  fun onWebViewScrapedStocks(dtos: List<ChartinkScannedStockDto>) {
    val firstScannerId = currentDashboard.value?.scanners?.firstOrNull()?.id
    repository.mergeLiveScannedStocks(
      dtos = dtos,
      scannerId = firstScannerId,
      scannerTitle = "Dashboard #${currentDashboard.value?.id ?: "488230"} Web Sync"
    )
    val scrapedSymbols = dtos.map { it.symbol.uppercase() }.distinct().take(30)
    if (scrapedSymbols.isNotEmpty()) {
      viewModelScope.launch(Dispatchers.IO) {
        try {
          repository.fetchAndApplyBatchQuotes(scrapedSymbols)
          repository.fetchAndApplyBatchFundamentals(scrapedSymbols)
        } catch (_: Exception) {
        }
      }
    }
    val now = SimpleDateFormat("hh:mm:ss a", Locale.US).apply {
      timeZone = com.example.util.MarketHoursUtil.IST_TIME_ZONE
    }.format(Date())
    _lastUpdatedTime.value = "Web Synced ($now IST)"
  }

  fun switchDashboard(dashboardId: String) {
    repository.switchDashboard(dashboardId)
    pushProfileToCloud(dashboardIdOverride = dashboardId)
    triggerAutoRefreshTick()
  }

  fun toggleWatchlist(symbol: String) {
    repository.toggleWatchlist(symbol)
    val user = firebaseUser.value
    val repo = firestoreRepo
    if (user != null && repo != null) {
      val cleanSym = symbol.trim().uppercase()
      val isNowStarred = repository.watchlistSymbols.value.contains(cleanSym)
      viewModelScope.launch {
        try {
          if (isNowStarred) {
            val stock = repository.getStockBySymbol(cleanSym)
            repo.addToWatchlist(
              symbol = cleanSym,
              companyName = stock?.name ?: cleanSym,
              exchange = stock?.exchange ?: "NSE"
            )
          } else {
            repo.removeFromWatchlist(cleanSym)
          }
          _cloudSyncError.value = null
          _isCloudSynced.value = true
        } catch (e: CancellationException) {
          throw e
        } catch (e: Exception) {
          val root = unwrapFirestoreError(e) ?: e
          _cloudSyncError.value = root.localizedMessage ?: "Watchlist cloud sync failed"
        }
      }
    }
  }

  fun openFirebaseAccountDialog() {
    showFirebaseAccountDialog.value = true
  }

  fun closeFirebaseAccountDialog() {
    showFirebaseAccountDialog.value = false
  }

  fun retryCloudSync() {
    if (!_isCloudSyncEnabled.value) {
      _isCloudSyncEnabled.value = true
    }
    val user = firebaseUser.value ?: authManager?.currentUser?.value
    if (user == null) {
      _isCloudSynced.value = false
      _cloudSyncError.value = "Sign in with Google to enable Chartink cloud settings sync."
      showFirebaseAccountDialog.value = true
      return
    }
    _cloudSyncError.value = null
    startCloudSync(user)
  }

  private fun stopCloudSync() {
    cloudSyncJob?.cancel()
    cloudSyncJob = null
    syncedWatchlistCount.value = 0
    _isCloudSynced.value = false
    _cloudSyncError.value = null
  }

  private fun buildLocalCustomScannersForCloud(): List<UserCustomScanner> {
    val defaultId = defaultScreenerId.value
    val customized = repository.getCustomizedScannersSnapshot()
    val versionsMap = savedScannerVersions.value
    val allIds = (customized.keys + versionsMap.keys).distinct()
    val list = mutableListOf<UserCustomScanner>()
    for (sid in allIds) {
      val scanner = customized[sid] ?: repository.getBaselineScanner(sid) ?: continue
      list.add(
        UserCustomScanner(
          scannerId = scanner.id,
          title = scanner.title,
          description = scanner.description,
          chartinkQuery = scanner.chartinkQuery,
          timeframe = scanner.timeframe,
          category = scanner.category,
          isPinned = scanner.id !in (dashboards.value.flatMap { it.scanners }.map { it.id }),
          isCustomized = customized.containsKey(sid),
          isDefault = scanner.isDefault || defaultId == scanner.id,
          matchAll = scanner.matchAll,
          optionalColumns = scanner.optionalColumns,
          versionHistoryJson = repository.serializeScannerVersionsJson(sid)
        )
      )
    }
    for (saved in savedScreeners.value) {
      if (list.none { it.scannerId == saved.id }) {
        list.add(
          UserCustomScanner(
            scannerId = saved.id,
            title = saved.name,
            description = "Custom Screener (${saved.segment})",
            chartinkQuery = saved.buildFullChartinkQuery(),
            timeframe = saved.clauses.firstOrNull()?.timeframe ?: "5 min",
            category = "Custom Pro",
            isPinned = saved.isDefault || defaultId == saved.id,
            isCustomized = true,
            isDefault = saved.isDefault || defaultId == saved.id,
            matchAll = saved.matchAll
          )
        )
      }
    }
    return list
  }

  private fun pushProfileToCloud(
    dashboardIdOverride: String? = null,
    defaultIdOverride: String? = null
  ) {
    if (!_isCloudSyncEnabled.value) return
    val user = firebaseUser.value ?: return
    val repo = firestoreRepo ?: return
    viewModelScope.launch {
      try {
        repo.saveUserProfile(
          displayName = user.displayName.orEmpty(),
          email = user.email.orEmpty(),
          selectedDashboardId = dashboardIdOverride ?: currentDashboard.value?.id ?: "488230",
          refreshIntervalSec = _refreshIntervalSec.value,
          defaultScreenerId = defaultIdOverride ?: defaultScreenerId.value.orEmpty()
        )
        _cloudSyncError.value = null
        _isCloudSynced.value = true
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        val root = unwrapFirestoreError(e) ?: e
        _cloudSyncError.value = root.localizedMessage ?: "Profile cloud sync failed"
      }
    }
  }

  private fun pushCustomScannerToCloud(
    scanner: Scanner,
    isPinned: Boolean = false,
    isDefaultOverride: Boolean? = null
  ) {
    if (!_isCloudSyncEnabled.value) return
    firebaseUser.value ?: return
    val repo = firestoreRepo ?: return
    viewModelScope.launch {
      try {
        repo.saveCustomScanner(
          scannerId = scanner.id,
          title = scanner.title,
          description = scanner.description,
          chartinkQuery = scanner.chartinkQuery,
          timeframe = scanner.timeframe,
          category = scanner.category,
          isPinned = isPinned,
          isCustomized = scanner.isCustomized,
          isDefault = isDefaultOverride ?: (scanner.isDefault || defaultScreenerId.value == scanner.id),
          matchAll = scanner.matchAll,
          optionalColumns = scanner.optionalColumns,
          versionHistoryJson = repository.serializeScannerVersionsJson(scanner.id)
        )
        _cloudSyncError.value = null
        _isCloudSynced.value = true
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        val root = unwrapFirestoreError(e) ?: e
        _cloudSyncError.value = root.localizedMessage ?: "Scanner cloud sync failed"
      }
    }
  }

  private fun startCloudSync(user: FirebaseUser) {
    if (!_isCloudSyncEnabled.value) {
      stopCloudSync()
      return
    }
    val repo = firestoreRepo ?: return
    cloudSyncJob?.cancel()
    cloudSyncJob = viewModelScope.launch {
      try {
        // Pull existing cloud profile FIRST so a newly signed-in device inherits saved cloud settings
        // rather than overwriting cloud refreshIntervalSec / defaultScreenerId with local defaults.
        val existingProfile = runCatching { repo.fetchUserProfileOnce() }.getOrNull()
        val effectiveDashboardId = existingProfile?.selectedDashboardId?.takeIf { it.isNotBlank() }
          ?: currentDashboard.value?.id
          ?: "488230"
        val effectiveRefreshSec = existingProfile?.refreshIntervalSec?.takeIf { it in 60..3600 }
          ?: _refreshIntervalSec.value
        val effectiveDefaultId = existingProfile?.defaultScreenerId?.takeIf { it.isNotBlank() }
          ?: defaultScreenerId.value.orEmpty()

        if (existingProfile != null) {
          if (effectiveRefreshSec != _refreshIntervalSec.value) {
            _refreshIntervalSec.value = effectiveRefreshSec
            _refreshCountdown.value = effectiveRefreshSec
          }
          if (effectiveDefaultId.isNotBlank()) {
            latestProfileDefaultId = effectiveDefaultId
            if (defaultScreenerId.value != effectiveDefaultId) {
              repository.setDefaultScreener(effectiveDefaultId)
            }
          }
        }

        val desiredDisplayName = user.displayName.orEmpty().trim().take(120)
        val desiredEmail = user.email.orEmpty().trim().take(160)
        val shouldPersistProfile = existingProfile == null ||
          existingProfile.displayName != desiredDisplayName ||
          existingProfile.email != desiredEmail ||
          existingProfile.selectedDashboardId != effectiveDashboardId ||
          existingProfile.refreshIntervalSec != effectiveRefreshSec ||
          existingProfile.defaultScreenerId != effectiveDefaultId

        if (shouldPersistProfile) {
          repo.saveUserProfile(
            displayName = desiredDisplayName,
            email = desiredEmail,
            selectedDashboardId = effectiveDashboardId,
            refreshIntervalSec = effectiveRefreshSec,
            defaultScreenerId = effectiveDefaultId
          )
        }
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        val root = unwrapFirestoreError(e) ?: e
        _cloudSyncError.value = root.localizedMessage ?: "Profile sync failed"
      }

      try {
        repo.seedChartinkWatchlistIfNeeded(repository.watchlistSymbols.value) { sym ->
          val st = repository.getStockBySymbol(sym)
          (st?.name ?: sym) to (st?.exchange ?: "NSE")
        }
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        val root = unwrapFirestoreError(e) ?: e
        _cloudSyncError.value = root.localizedMessage ?: "Watchlist cloud seed failed"
      }

      try {
        val localScanners = buildLocalCustomScannersForCloud()
        if (localScanners.isNotEmpty()) {
          repo.seedCustomScannersIfNeeded(localScanners)
        }
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        val root = unwrapFirestoreError(e) ?: e
        _cloudSyncError.value = root.localizedMessage ?: "Scanner cloud seed failed"
      }

      launch {
        repo.observeUserProfile()
          .catch { error ->
            val fsErr = unwrapFirestoreError(error)
            if (fsErr == null && error is CancellationException) throw error
            val root = fsErr ?: error
            _isCloudSynced.value = false
            _cloudSyncError.value = root.localizedMessage ?: "Profile sync paused"
          }
          .collect { profile ->
            if (profile != null) {
              profile.defaultScreenerId.takeIf { it.isNotBlank() }?.let { defId ->
                latestProfileDefaultId = defId
                if (defaultScreenerId.value != defId) {
                  repository.setDefaultScreener(defId)
                }
              }
              if (profile.refreshIntervalSec in 60..3600) {
                _refreshIntervalSec.value = profile.refreshIntervalSec
              }
              _cloudSyncError.value = null
              _isCloudSynced.value = true
            }
          }
      }

      launch {
        repo.observeWatchlist()
          .catch { error ->
            val fsErr = unwrapFirestoreError(error)
            if (fsErr == null && error is CancellationException) throw error
            val root = fsErr ?: error
            _isCloudSynced.value = false
            _cloudSyncError.value = root.localizedMessage ?: "Atlas watchlist sync paused"
          }
          .collect { cloudItems ->
            syncedWatchlistCount.value = cloudItems.size
            val cloudSymbols = cloudItems.map { it.symbol.trim().uppercase() }
              .filter { it.isNotBlank() }
              .toSet()
            if (cloudSymbols != repository.watchlistSymbols.value) {
              repository.replaceWatchlistFromCloud(cloudSymbols)
            }
            _cloudSyncError.value = null
            _isCloudSynced.value = true
          }
      }

      launch {
        repo.observeCustomScanners()
          .catch { error ->
            val fsErr = unwrapFirestoreError(error)
            if (fsErr == null && error is CancellationException) throw error
            val root = fsErr ?: error
            _isCloudSynced.value = false
            _cloudSyncError.value = root.localizedMessage ?: "Custom scanner sync paused"
          }
          .collect { scanners ->
            repository.applyCloudCustomScanners(scanners, latestProfileDefaultId)
            _cloudSyncError.value = null
            _isCloudSynced.value = true
          }
      }
    }
  }

  fun openWatchlistScreen() {
    _isViewingWatchlist.value = true
    refreshWatchlistMarketData()
  }

  fun closeWatchlistScreen() {
    _isViewingWatchlist.value = false
  }

  fun refreshWatchlistMarketData() {
    viewModelScope.launch {
      _isRefreshingWatchlistPrices.value = true
      try {
        val trackedSymbols = repository.watchlistSymbols.value.toList()
        val allSymbols = (trackedSymbols + repository.stocks.value.take(15).map { it.symbol }).distinct()
        if (allSymbols.isNotEmpty()) {
          repository.fetchAndApplyBatchQuotes(allSymbols)
        }
      } catch (_: Exception) {
      } finally {
        _isRefreshingWatchlistPrices.value = false
      }
    }
  }

  fun addSymbolToWatchlistGroup(groupId: String, symbol: String) {
    repository.addSymbolToWatchlistGroup(groupId, symbol)
  }

  fun removeSymbolFromWatchlistGroup(groupId: String, symbol: String) {
    repository.removeSymbolFromWatchlistGroup(groupId, symbol)
  }

  fun createWatchlistGroup(name: String, initialSymbols: List<String> = emptyList()) {
    repository.createWatchlistGroup(name, initialSymbols)
  }

  fun deleteWatchlistGroup(groupId: String) {
    repository.deleteWatchlistGroup(groupId)
  }

  fun renameWatchlistGroup(groupId: String, newName: String) {
    repository.renameWatchlistGroup(groupId, newName)
  }

  fun setStockFolders(symbol: String, selectedFolderIds: Set<String>) {
    repository.setStockFolders(symbol, selectedFolderIds)
  }

  private val _tradingViewChartUrl = MutableStateFlow<String?>(null)
  val tradingViewChartUrl: StateFlow<String?> = _tradingViewChartUrl.asStateFlow()

  fun attachContext(context: android.content.Context) {
    appContext = context.applicationContext
    repository.attachContext(context)

    // Initialize Firebase Auth and Firestore Cloud Repository (Activity handles silent CredentialManager auto sign-in)
    if (authManager == null) {
      val firebaseReady = runCatching {
        if (com.google.firebase.FirebaseApp.getApps(context.applicationContext).isEmpty()) {
          com.google.firebase.FirebaseApp.initializeApp(context.applicationContext) != null
        } else {
          true
        }
      }.getOrDefault(false)

      if (firebaseReady) {
        runCatching {
          val authMgr = FirebaseAuthManager(context.applicationContext)
          authManager = authMgr
          firestoreRepo = FirebaseTradingRepository(context.applicationContext)

          viewModelScope.launch {
            authMgr.currentUser.collect { user ->
              firebaseUser.value = user
              if (user != null && _isCloudSyncEnabled.value) {
                startCloudSync(user)
              } else {
                stopCloudSync()
              }
            }
          }
          viewModelScope.launch {
            authMgr.isAuthenticating.collect { isFirebaseAuthenticating.value = it }
          }
          viewModelScope.launch {
            authMgr.authErrorMessage.collect { firebaseAuthError.value = it }
          }
        }
      }
    }

    // Bridge any existing chartink.com web login cookies into the native network client
    val savedChartinkCookies = com.example.data.auth.SeparatedPlatformAuthManager
      .readCookieHeaderSafe(com.example.data.auth.ScreenerPlatform.CHARTINK.cookieDomainUrl)
    if (!savedChartinkCookies.isNullOrBlank()) {
      networkClient.syncWebSessionCookies(savedChartinkCookies)
    }

    _dhanBrokerStatus.value = dhanBrokerManager.loadSavedSession(context.applicationContext)
    val prefs = context.applicationContext.getSharedPreferences("chartink_last_symbol_prefs", android.content.Context.MODE_PRIVATE)
    val savedSym = prefs.getString("last_symbol", "RELIANCE").orEmpty().ifBlank { "RELIANCE" }
    val savedExch = prefs.getString("last_exchange", "NSE").orEmpty().ifBlank { "NSE" }
    val savedRefresh = prefs.getInt("refresh_interval_sec", -1)
    if (savedRefresh in 60..3600) {
      _refreshIntervalSec.value = savedRefresh
      _refreshCountdown.value = savedRefresh
    }
    _lastSelectedStockSymbol.value = savedSym
    _lastSelectedStockExchange.value = savedExch
  }

  fun openTradingView(stock: Stock) {
    // Route directly to our native real-time NSE/BSE StockDetail + MP Candlestick screen
    // instead of the delayed external TradingView WebView.
    _tradingViewChartUrl.value = null
    selectStock(stock)
  }

  /**
   * Opens the native real-time pro candlestick chart screen for the previously selected stock
   * symbol (or RELIANCE if none was selected yet).
   */
  fun openTradingViewForLastSelectedStock() {
    val sym = _selectedStock.value?.symbol
      ?: _showMpCandleChartForStock.value?.symbol
      ?: _quickAnalysisStock.value?.symbol
      ?: _lastSelectedStockSymbol.value.ifBlank { "RELIANCE" }
    val stock = repository.getStockBySymbol(sym)
      ?: repository.getOrUpdateStockFromChartink(symbol = sym)
    openTradingView(stock)
  }

  fun connectDhanBrokerApi(clientId: String, accessToken: String, onSuccess: () -> Unit = {}) {
    _dhanAuthErrorMessage.value = null
    _isConnectingDhan.value = true
    viewModelScope.launch {
      val result = dhanBrokerManager.connectWithApiCredentials(appContext, clientId, accessToken)
      _isConnectingDhan.value = false
      result.fold(
        onSuccess = { status ->
          _dhanBrokerStatus.value = status
          _dhanAuthErrorMessage.value = null
          _selectedStock.value?.let { refreshStockRealtimeQuote(it.symbol) }
          onSuccess()
        },
        onFailure = { err ->
          _dhanAuthErrorMessage.value = err.message ?: "Failed to authenticate Dhan account"
        }
      )
    }
  }

  fun markDhanWebBrokerConnected(detectedClientId: String = "", capturedOAuthToken: String = "") {
    _dhanBrokerStatus.value = dhanBrokerManager.markWebBrokerAuthenticated(
      context = appContext,
      detectedClientId = detectedClientId,
      capturedOAuthToken = capturedOAuthToken
    )
    _dhanAuthErrorMessage.value = null
    _selectedStock.value?.let { refreshStockRealtimeQuote(it.symbol) }
  }

  fun onDhanOAuthCallbackUrl(callbackUrl: String) {
    dhanBrokerManager.extractAndPersistOAuthCallback(appContext, callbackUrl)?.let { updatedStatus ->
      _dhanBrokerStatus.value = updatedStatus
      _dhanAuthErrorMessage.value = null
      _selectedStock.value?.let { refreshStockRealtimeQuote(it.symbol) }
    }
  }

  fun disconnectDhanBroker() {
    _dhanBrokerStatus.value = dhanBrokerManager.disconnect(appContext)
    _dhanAuthErrorMessage.value = null
  }

  fun clearDhanAuthError() {
    _dhanAuthErrorMessage.value = null
  }

  fun closeTradingView() {
    _tradingViewChartUrl.value = null
  }

  fun addAlert(symbol: String, price: Double, isAbove: Boolean, note: String) {
    repository.addAlert(symbol, price, isAbove, note)
  }

  fun editAlert(id: String, price: Double, isAbove: Boolean, note: String) {
    repository.editAlert(id, price, isAbove, note)
  }

  fun toggleAlert(id: String) {
    repository.toggleAlert(id)
  }

  fun deleteAlert(id: String) {
    repository.deleteAlert(id)
  }

  fun manualRefresh() {
    _refreshCountdown.value = _refreshIntervalSec.value
    triggerAutoRefreshTick()
  }

  // Pro Manual Screener Methods
  fun setSegment(segment: String) {
    _customSegment.value = segment
    runCustomScan()
  }

  fun setMatchAll(matchAll: Boolean) {
    _matchAllClauses.value = matchAll
    runCustomScan()
  }

  fun addScreenerClause() {
    val newClause = ScreenerClause(
      id = "clause-${System.currentTimeMillis()}",
      timeframe = "5 minute",
      offset = "[0]",
      indicator = "RSI(14)",
      operator = ">=",
      compareToType = "VALUE",
      value = 60.0,
      compareIndicator = "VWAP",
      multiplier = 1.0
    )
    _screenerClauses.value = _screenerClauses.value + newClause
    runCustomScan()
  }

  fun updateScreenerClause(updated: ScreenerClause) {
    _screenerClauses.value = _screenerClauses.value.map { if (it.id == updated.id) updated else it }
    runCustomScan()
  }

  fun removeScreenerClause(id: String) {
    if (_screenerClauses.value.size > 1) {
      _screenerClauses.value = _screenerClauses.value.filterNot { it.id == id }
      runCustomScan()
    }
  }

  fun setRawQueryOverride(raw: String) {
    _rawQueryOverride.value = raw
  }

  fun buildActiveChartinkQuery(): String {
    if (_rawQueryOverride.value.isNotBlank()) return _rawQueryOverride.value
    val temp = SavedScreener(
      id = "temp",
      name = "Temp",
      segment = _customSegment.value,
      matchAll = _matchAllClauses.value,
      clauses = _screenerClauses.value
    )
    return temp.buildFullChartinkQuery()
  }

  fun loadSavedScreener(screener: SavedScreener) {
    _customSegment.value = screener.segment
    _matchAllClauses.value = screener.matchAll
    _screenerClauses.value = screener.clauses
    _rawQueryOverride.value = screener.rawQueryOverride.orEmpty()
    runCustomScan()
  }

  fun saveCurrentManualScreener(name: String) {
    if (name.isBlank()) return
    val saved = SavedScreener(
      id = "scr-${System.currentTimeMillis()}",
      name = name.trim(),
      segment = _customSegment.value,
      matchAll = _matchAllClauses.value,
      clauses = _screenerClauses.value,
      rawQueryOverride = _rawQueryOverride.value.takeIf { it.isNotBlank() }
    )
    repository.saveCustomScreener(saved)
    val user = firebaseUser.value
    val repo = firestoreRepo
    if (user != null && repo != null) {
      viewModelScope.launch {
        try {
          repo.saveCustomScanner(
            scannerId = saved.id,
            title = saved.name,
            description = "Custom Manual Pro Screener (${saved.segment})",
            chartinkQuery = saved.buildFullChartinkQuery(),
            timeframe = saved.clauses.firstOrNull()?.timeframe ?: "5 min",
            category = "Custom Pro",
            isPinned = false,
            isCustomized = true,
            isDefault = false,
            matchAll = saved.matchAll
          )
          _cloudSyncError.value = null
          _isCloudSynced.value = true
        } catch (e: CancellationException) {
          throw e
        } catch (e: Exception) {
          val root = unwrapFirestoreError(e) ?: e
          _cloudSyncError.value = root.localizedMessage ?: "Failed to sync saved screener"
        }
      }
    }
  }

  fun pinCurrentScreenerToDashboard(title: String) {
    val cleanTitle = title.ifBlank { "Custom Pro Scan (${_customSegment.value})" }
    val query = buildActiveChartinkQuery()
    val tf = _screenerClauses.value.firstOrNull()?.timeframe ?: "5 min"
    val matchedSymbols = _customScanResults.value.map { it.symbol }
    repository.addScannerWidgetToCurrentDashboard(
      title = cleanTitle,
      description = "Custom Manual Pro Screener pinned to Dashboard #${currentDashboard.value?.id ?: "488230"}",
      chartinkQuery = query,
      timeframe = tf,
      matchedSymbols = matchedSymbols
    )
  }

  fun runCustomScan() {
    val localMatches = repository.executeMultiClauseScan(
      segment = _customSegment.value,
      matchAll = _matchAllClauses.value,
      clauses = _screenerClauses.value
    )
    _customScanResults.value = localMatches

    // Request de-duplication: skip if a network scan is already active
    if (_isScanningNetwork.value) return
    val query = buildActiveChartinkQuery()
    viewModelScope.launch {
      _isScanningNetwork.value = true
      try {
        val liveDtos = networkClient.executeLiveScan(query, currentDashboard.value?.id ?: "488230")
        if (!liveDtos.isNullOrEmpty()) {
          repository.mergeLiveScannedStocks(liveDtos, null, "Manual Pro Screener")
          val symbols = liveDtos.map { it.symbol.uppercase() }.toSet()
          val liveStocks = repository.stocks.value.filter { symbols.contains(it.symbol.uppercase()) }
          if (liveStocks.isNotEmpty()) {
            _customScanResults.value = liveStocks
          }
          val symList = symbols.toList().take(30)
          viewModelScope.launch(Dispatchers.IO) {
            try {
              repository.fetchAndApplyBatchQuotes(symList)
              repository.fetchAndApplyBatchFundamentals(symList)
            } catch (_: Exception) {
            }
          }
        }
      } finally {
        _isScanningNetwork.value = false
      }
    }
  }

  private fun loadCandles(symbol: String, timeframe: String, forceRefresh: Boolean = false) {
    val cleanSym = symbol.trim().uppercase()
    val normTf = timeframe.trim().ifBlank { "1D" }
    if (cleanSym.isBlank()) return

    val cached = repository.getCandlesForStock(cleanSym, normTf)
    if (!forceRefresh) {
      _candles.value = cached
    }
    _candlesError.value = null
    _isLoadingCandles.value = cached.isEmpty()

    candlesLoadJob?.cancel()
    candlesLoadJob = viewModelScope.launch {
      val fetched = try {
        repository.fetchAndCacheTimeframeCandles(cleanSym, normTf, forceRefresh = forceRefresh)
      } catch (_: Exception) {
        emptyList()
      }

      val currentActiveSym = _selectedStock.value?.symbol ?: _showMpCandleChartForStock.value?.symbol
      if ((currentActiveSym == null || currentActiveSym.equals(cleanSym, ignoreCase = true)) &&
        _selectedTimeframe.value.equals(normTf, ignoreCase = true)
      ) {
        _isLoadingCandles.value = false
        if (fetched.isNotEmpty()) {
          _candles.value = fetched
          _candlesError.value = null
          _stockDetailLastUpdatedMillis.value = System.currentTimeMillis()
        } else if (_candles.value.isEmpty()) {
          _candlesError.value = "Exchange $normTf candles temporarily unavailable"
        }
      }
    }
  }

  private fun loadTtmCandles(symbol: String, forceRefresh: Boolean = false) {
    val cleanSym = symbol.trim().uppercase()
    if (cleanSym.isBlank()) return
    if (!forceRefresh) {
      _ttmCandles.value = repository.getTtmCandlesForStock(cleanSym)
    }
    viewModelScope.launch {
      val fetched = repository.fetchAndCacheTtmCandles(cleanSym, forceRefresh = forceRefresh)
      if (fetched.isNotEmpty() &&
        (_selectedStock.value?.symbol.equals(cleanSym, ignoreCase = true) ||
          _quickAnalysisStock.value?.symbol.equals(cleanSym, ignoreCase = true))
      ) {
        _ttmCandles.value = fetched
      }
    }
  }
}
