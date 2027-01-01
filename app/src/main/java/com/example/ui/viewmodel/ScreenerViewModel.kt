package com.example.ui.viewmodel

import android.util.Log
import androidx.compose.runtime.Stable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.chartink.AtlasLiveAlertStore
import com.example.chartink.AtlasLiveSnapshot
import com.example.data.local.CachedScreenerResultEntity
import com.example.data.local.LastViewedMarketSnapshot
import com.example.data.local.MarketDataCacheStore
import com.example.data.local.RecentSearchEntity
import com.example.data.local.SearchHistoryEntryType
import com.example.data.local.UserPreferencesRepository
import com.example.data.remote.OperationType
import com.example.data.remote.handleFirestoreError
import com.example.data.remote.unwrapFirestoreError
import com.example.data.repository.CloudSyncRepository
import com.example.data.repository.MarketRepository
import com.example.data.repository.MarketSyncResult
import com.example.data.repository.QuoteHub
import com.example.data.repository.SearchHistoryRepository
import com.example.data.repository.StockEnrichmentRepository
import com.example.domain.indicator.ExchangeDeduplicator
import com.example.domain.indicator.ScreenerCriteria
import com.example.domain.indicator.ScreenerEvaluator
import com.example.domain.indicator.TechnicalIndicators
import com.example.domain.indicator.defaultCriteriaForTab
import com.example.domain.indicator.toCriteria
import com.example.domain.model.ChangePercentFilter
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.ConditionLogic
import com.example.domain.model.ConditionMatchMode
import com.example.domain.model.FundamentalMetrics
import com.example.domain.model.FundamentalSummary
import com.example.domain.model.GrowwScreenerTab
import com.example.domain.model.IntradaySignal
import com.example.domain.model.IntradayStock
import com.example.domain.model.MacdSignalFilter
import com.example.domain.model.MarketCapCategory
import com.example.domain.model.MarketCapConditionRule
import com.example.domain.model.MarketCapMinFilter
import com.example.domain.model.MarketIndex
import com.example.domain.model.PriceIndicatorTimeframe
import com.example.domain.model.PriceRangeFilter
import com.example.domain.model.RsiZone
import com.example.domain.model.RuleComparisonOperator
import com.example.domain.model.SavedScreener
import com.example.domain.model.ScoreRating
import com.example.domain.model.ScreenerConditionConfig
import com.example.domain.model.ScreenerConditionInstance
import com.example.domain.model.ScreenerConditionType
import com.example.domain.model.ScreenerFilterGroup
import com.example.domain.model.ScreenerPreset
import com.example.domain.model.ScreenerViewMode
import com.example.domain.model.ShareholdingPdfMetric
import com.example.domain.model.SortOption
import com.example.domain.model.StockMetadata
import com.example.domain.model.TechnicalSummary
import com.example.domain.model.VolumeWeekAvgFilter
import com.example.domain.model.Week52HighFilter
import com.example.domain.model.Week52LowFilter
import com.example.domain.model.defaultChartinkScreenerConditionConfig
import com.example.domain.model.defaultMarketCapRules
import com.example.notifications.NewDetectedStockEntry
import com.example.notifications.NewStockAlertNotificationItem
import com.example.notifications.ScreenerNewStockAlertTracker
import com.example.ui.components.Formatters
import com.example.util.MarketHoursUtil
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Calendar
import java.util.Collections
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

@Stable
data class AllScreenerSubGroupSummary(
    val groupId: String,
    val title: String,
    val matchedStocks: List<IntradayStock>
)

@Stable
data class AllScreenerCardSummary(
    val id: String,
    val name: String,
    val totalCount: Int,
    val universeCount: Int,
    val isAlertEnabled: Boolean,
    val isBuiltIn: Boolean,
    val builtInTab: GrowwScreenerTab? = null,
    val savedScreener: SavedScreener? = null,
    val groupJoinMode: ConditionLogic = ConditionLogic.AND,
    val subGroups: List<AllScreenerSubGroupSummary> = emptyList(),
    val matchedStocks: List<IntradayStock> = emptyList(),
    val matchedGroupsBySymbol: Map<String, List<String>> = emptyMap()
)

@Stable
data class ScreenerUiState(
    val isLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    val isLiveFeed: Boolean = false,
    val isOffline: Boolean = false,
    val isAutoLiveEnabled: Boolean = true,
    val autoRefreshIntervalSec: Int = 5,
    val dataSaverEnabled: Boolean = true,
    val isAfterHoursAutoEnabled: Boolean = false,
    val isMarketOpen: Boolean = MarketHoursUtil.isIndianMarketOpen(),
    val statusMessage: String? = null,
    val actionFeedback: String? = null,
    val lastSyncedMillis: Long = 0L,
    val cachedScreenerSyncedMillis: Long = 0L,
    val cachedScreenerSummary: String? = null,
    val indices: List<MarketIndex> = emptyList(),
    val allStocks: List<IntradayStock> = emptyList(),
    val filteredStocks: List<IntradayStock> = emptyList(),
    val availableSectors: List<String> = emptyList(),
    val watchlistStocks: List<IntradayStock> = emptyList(),
    val watchlistSymbols: Set<String> = emptySet(),
    val filters: ScreenerCriteria = ScreenerCriteria(),
    val viewMode: ScreenerViewMode = ScreenerViewMode.TABLE,
    val savedScreeners: List<SavedScreener> = emptyList(),
    val builtInConfigs: Map<GrowwScreenerTab, SavedScreener> = emptyMap(),
    val deletedBuiltInTabs: Set<GrowwScreenerTab> = emptySet(),
    val activeSavedScreenerId: String? = null,
    val hasUnsavedChanges: Boolean = false,
    val isCloudSynced: Boolean = false,
    val cloudSyncError: String? = null,
    val universeStockCount: Int = 0,
    val universeHash: String = "",
    val lastForceSyncSummary: String? = null,
    val recentSearches: List<RecentSearchEntity> = emptyList(),
    val screenerAlertIds: Set<String> = emptySet(),
    val activeScreenerAlertsEnabled: Boolean = false,
    val newStocksWatchlist: List<NewDetectedStockEntry> = emptyList(),
    val newStockAlertHistory: List<NewStockAlertNotificationItem> = emptyList(),
    val isAtlasLiveSelected: Boolean = false,
    val isAllScreenersSelected: Boolean = false,
    val openedFromAllScreeners: Boolean = false,
    val allScreenersSummaries: List<AllScreenerCardSummary> = emptyList(),
    val screenerConfluenceCounts: Map<String, Int> = emptyMap(),
    val growScreenerStocks: List<IntradayStock> = emptyList(),
    val atlasLiveSymbols: List<String> = emptyList(),
    val atlasWidgetsBySymbol: Map<String, Set<String>> = emptyMap(),
    val qualityUniverseActiveSymbols: Set<String> = emptySet(),
    val qualityUniverseActiveCount: Int = 0,
    val qualityUniverseDroppedCount: Int = 0,
    val qualityUniverseLastScanDateIst: String = "",
    val isRefreshingQualityList: Boolean = false,
    val matchedGroupsBySymbol: Map<String, List<String>> = emptyMap()
) {
    fun displayNameForTab(tab: GrowwScreenerTab): String =
        builtInConfigs[tab]?.name?.trim()?.takeIf { it.isNotEmpty() } ?: tab.label

    val activeCustomScreener: SavedScreener?
        get() = activeSavedScreenerId?.let { id -> savedScreeners.firstOrNull { it.id == id } }

    val activeScreenerName: String
        get() = activeCustomScreener?.name ?: displayNameForTab(filters.screenerTab)

    fun isBuiltInAlertEnabled(tab: GrowwScreenerTab): Boolean =
        ScreenerNewStockAlertTracker.builtInAlertId(tab) in screenerAlertIds

    val activeSavedScreenerAlertEnabled: Boolean
        get() = when {
            com.example.domain.indicator.isMasterQualityScreener(activeCustomScreener) -> false
            activeSavedScreenerId != null -> activeSavedScreenerId in screenerAlertIds
            else -> isBuiltInAlertEnabled(filters.screenerTab)
        }

    val activeScreenerAlertCount: Int
        get() = savedScreeners.count {
            !com.example.domain.indicator.isMasterQualityScreener(it) && it.id in screenerAlertIds
        }

    val unreadNewStockAlertCount: Int
        get() = newStockAlertHistory.count { !it.isRead }
}

data class ScreenerNewStockEvent(
    val screenerId: String,
    val screenerName: String,
    val newStocks: List<IntradayStock>,
    val detectedAtMillis: Long
)

private data class SyncMeta(
    val isRefreshing: Boolean = false,
    val isLiveFeed: Boolean = false,
    val isOffline: Boolean = false,
    val statusMessage: String? = null,
    val hasCompletedInitialSync: Boolean = false,
    val isAutoLiveEnabled: Boolean = true,
    val autoRefreshIntervalSec: Int = 5,
    val isAfterHoursAutoEnabled: Boolean = false,
    val isMarketOpen: Boolean = MarketHoursUtil.isIndianMarketOpen(),
    val lastVerifiedPollMillis: Long = 0L,
    val actionFeedback: String? = null,
    val isCloudSynced: Boolean = false,
    val cloudSyncError: String? = null,
    val lastForceSyncSummary: String? = null
)

class ScreenerViewModel(
    private val marketRepository: MarketRepository,
    private val prefsRepository: UserPreferencesRepository,
    private val cloudSyncRepository: CloudSyncRepository? = null,
    private val currentUserId: String? = null,
    private val marketDataCacheStore: MarketDataCacheStore? = null,
    private val searchHistoryRepository: SearchHistoryRepository? = null,
    private val enrichmentRepository: StockEnrichmentRepository? = null,
    private val quoteHub: QuoteHub? = null,
    private val masterQualityRepository: com.example.data.repository.MasterQualityRepository? = null
) : ViewModel() {

    private val defaultInitialCriteria: ScreenerCriteria = defaultCriteriaForTab(GrowwScreenerTab.INTRADAY)
    private val initialScreenerUiState: ScreenerUiState = ScreenerUiState(
        isLoading = true,
        isLiveFeed = false,
        filters = defaultInitialCriteria
    )
    private val fastSnapshotFlow = MutableStateFlow<LastViewedMarketSnapshot?>(null)

    private val filterFlow = MutableStateFlow(defaultInitialCriteria)
    val liveFilters: StateFlow<ScreenerCriteria> = filterFlow.asStateFlow()
    private val syncMetaFlow = MutableStateFlow(SyncMeta())
    private val viewModeFlow = MutableStateFlow(ScreenerViewMode.TABLE)
    private val activeSavedIdFlow = MutableStateFlow<String?>(null)
    private val atlasLiveSelectedFlow = MutableStateFlow(false)
    private val allScreenersSelectedFlow = MutableStateFlow(false)
    private val openedFromAllScreenersFlow = MutableStateFlow(false)
    private val qualityRefreshingFlow = MutableStateFlow(false)
    private val qualityActiveStocksFlow = MutableStateFlow<Map<String, com.example.data.local.QualityFundamentalStock>>(emptyMap())
    private val qualitySummaryFlow = MutableStateFlow(com.example.data.repository.MasterQualitySummary())
    @Volatile
    private var didReevalFsFromCacheThisSession: Boolean = false
    @Volatile
    private var hasReceivedInitialCloudMqSnapshot: Boolean = false
    private var latestStocksForQuality: List<IntradayStock> = emptyList()
    private var latestSavedScreeners: List<SavedScreener> = emptyList()
    private var latestBuiltInConfigs: Map<GrowwScreenerTab, SavedScreener> = emptyMap()
    private var latestDeletedBuiltInTabs: Set<GrowwScreenerTab> = emptySet()
    private var latestScreenerTombstones: Map<String, Long> = emptyMap()
    private var latestWatchlistSymbols: Set<String> = UserPreferencesRepository.DEFAULT_WATCHLIST_SYMBOLS
    private var latestPortfolioSymbols: Set<String> = emptySet()
    private var latestAlertSymbols: Set<String> = emptySet()
    @Volatile
    private var latestNewStocksWatchlistSymbols: List<String> = emptyList()
    @Volatile
    private var latestNotificationHistorySymbols: List<String> = emptyList()
    @Volatile
    private var latestScreenerAlertIds: Set<String> = emptySet()
    @Volatile
    private var latestVisibleScreenerSymbols: Set<String> = emptySet()
    private val syncInFlight = AtomicBoolean(false)
    private val indexSyncInFlight = AtomicBoolean(false)
    private var activeHydrationJob: Job? = null
    private var activeHydrationKey: PriceHydrationSpec? = null
    private var activePdfHydrationJob: Job? = null
    private var cloudSyncJob: Job? = null
    private var conditionSyncJob: Job? = null
    @Volatile
    private var activeTableTsTimeframe: ChartTimeframe? = null

    private val _alertToastEvents = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val alertToastEvents: SharedFlow<String> = _alertToastEvents.asSharedFlow()
    private val _newStockAlertEvents = MutableSharedFlow<ScreenerNewStockEvent>(extraBufferCapacity = 32)
    val newStockAlertEvents: SharedFlow<ScreenerNewStockEvent> = _newStockAlertEvents.asSharedFlow()
    private val freshlyArmedScreenerIds: MutableSet<String> = Collections.synchronizedSet(HashSet())
    private val pendingSavedUpserts = ConcurrentHashMap<String, SavedScreener>()
    private val pendingBuiltInUpserts = ConcurrentHashMap<GrowwScreenerTab, SavedScreener>()
    private val pendingSavedDeletes: MutableSet<String> = Collections.synchronizedSet(HashSet())
    private val pendingSavedDeleteTimestamps = ConcurrentHashMap<String, Long>()
    private val pendingBuiltInResets: MutableSet<GrowwScreenerTab> = Collections.synchronizedSet(HashSet())
    private val pendingBuiltInDeletes: MutableSet<GrowwScreenerTab> = Collections.synchronizedSet(HashSet())
    private val pendingBuiltInRestores: MutableSet<GrowwScreenerTab> = Collections.synchronizedSet(HashSet())
    private val pendingWatchlistAdds: MutableSet<String> = Collections.synchronizedSet(HashSet())
    private val pendingWatchlistRemoves: MutableSet<String> = Collections.synchronizedSet(HashSet())

    private val dataStoreMarketFlow: Flow<LastViewedMarketSnapshot?> = combine(
        fastSnapshotFlow,
        (marketDataCacheStore?.cachedMarketSnapshot ?: flowOf(null)).onStart { emit(null) }
    ) { fastSnap, dsSnap ->
        dsSnap ?: fastSnap
    }

    private val recentSearchesFlow: Flow<List<RecentSearchEntity>> =
        searchHistoryRepository?.recentSearches?.onStart { emit(emptyList()) } ?: flowOf(emptyList())

    private val offlineCacheBundleFlow = combine(
        marketRepository.observeCachedWatchlistStocks().onStart { emit(emptyList()) },
        marketRepository.observeLatestCachedScreenerResult().onStart { emit(null) },
        dataStoreMarketFlow,
        recentSearchesFlow,
        prefsRepository.screenerAlertIds.onStart { emit(emptySet()) }
    ) { cachedWatchlist, cachedScreener, dataStoreSnapshot, recentSearches, screenerAlertIds ->
        OfflineAndHistoryBundle(
            cachedWatchlist = cachedWatchlist,
            cachedScreener = cachedScreener,
            dataStoreSnapshot = dataStoreSnapshot,
            recentSearches = recentSearches,
            screenerAlertIds = screenerAlertIds
        )
    }

    private data class OfflineAndHistoryBundle(
        val cachedWatchlist: List<IntradayStock>,
        val cachedScreener: CachedScreenerResultEntity?,
        val dataStoreSnapshot: LastViewedMarketSnapshot?,
        val recentSearches: List<RecentSearchEntity>,
        val screenerAlertIds: Set<String>
    )

    private data class NewStockAlertsBundle(
        val activeScreenerAlertsEnabled: Boolean,
        val newStocksWatchlist: List<NewDetectedStockEntry>,
        val newStockAlertHistory: List<NewStockAlertNotificationItem>,
        val deletedBuiltInTabs: Set<GrowwScreenerTab> = emptySet()
    )

    private val newStockAlertsBundleFlow = combine(
        prefsRepository.activeScreenerNewStockAlertsEnabled.onStart { emit(false) },
        prefsRepository.newStockAlertHistory.onStart { emit(emptyList()) },
        prefsRepository.deletedBuiltInTabs.onStart { emit(emptySet()) }
    ) { activeEnabled, alertHistory, deletedBuiltIns ->
        latestDeletedBuiltInTabs = deletedBuiltIns
        val unifiedHistory = ScreenerNewStockAlertTracker.normalizeAndDeduplicateHistory(alertHistory)
        val unifiedWatchlist = unifiedHistory.map { item ->
            ScreenerNewStockAlertTracker.toDetectedWatchlistEntry(item)
        }
        latestNewStocksWatchlistSymbols = unifiedWatchlist
            .map { it.symbol.trim().uppercase(Locale.US) }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(24)
        latestNotificationHistorySymbols = unifiedHistory
            .map { it.symbol.trim().uppercase(Locale.US) }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(20)
        NewStockAlertsBundle(
            activeScreenerAlertsEnabled = activeEnabled,
            newStocksWatchlist = unifiedWatchlist,
            newStockAlertHistory = unifiedHistory,
            deletedBuiltInTabs = deletedBuiltIns
        )
    }

    private val marketAndPrefsFlow = combine(
        marketRepository.observeIndices().onStart { emit(emptyList()) },
        marketRepository.observeStocks().onStart { emit(emptyList()) },
        prefsRepository.watchlistSymbols.onStart { emit(UserPreferencesRepository.DEFAULT_WATCHLIST_SYMBOLS) },
        prefsRepository.savedScreeners.onStart { emit(emptyList()) },
        prefsRepository.builtInScreenerConfigs.onStart { emit(emptyMap()) }
    ) { indices, stocks, watchlist, savedScreeners, builtInConfigs ->
        latestWatchlistSymbols = watchlist
        latestSavedScreeners = savedScreeners
        latestBuiltInConfigs = builtInConfigs
        BaseMarketBundle(indices, stocks, watchlist, savedScreeners, builtInConfigs)
    }.combine(offlineCacheBundleFlow) { bundle, cacheBundle ->
        val dsSnapshot = cacheBundle.dataStoreSnapshot
        bundle.copy(
            cachedWatchlist = cacheBundle.cachedWatchlist,
            cachedScreener = cacheBundle.cachedScreener,
            dataStoreIndices = dsSnapshot?.toDomainIndices().orEmpty(),
            dataStoreStocks = dsSnapshot?.toDomainStocks().orEmpty(),
            dataStoreCachedAtMillis = dsSnapshot?.cachedAtMillis ?: 0L,
            recentSearches = cacheBundle.recentSearches,
            screenerAlertIds = cacheBundle.screenerAlertIds
        )
    }.combine(newStockAlertsBundleFlow) { bundle, alertsBundle ->
        bundle.copy(
            activeScreenerAlertsEnabled = alertsBundle.activeScreenerAlertsEnabled,
            newStocksWatchlist = alertsBundle.newStocksWatchlist,
            newStockAlertHistory = alertsBundle.newStockAlertHistory,
            deletedBuiltInTabs = alertsBundle.deletedBuiltInTabs
        )
    }.combine(
        enrichmentRepository?.shareholdingPdfBySymbol ?: flowOf(emptyMap())
    ) { bundle, pdfMap ->
        bundle.copy(shareholdingPdfMap = pdfMap)
    }

    private data class BaseMarketBundle(
        val indices: List<MarketIndex>,
        val stocks: List<IntradayStock>,
        val watchlist: Set<String>,
        val savedScreeners: List<SavedScreener>,
        val builtInConfigs: Map<GrowwScreenerTab, SavedScreener>,
        val cachedWatchlist: List<IntradayStock> = emptyList(),
        val cachedScreener: CachedScreenerResultEntity? = null,
        val dataStoreIndices: List<MarketIndex> = emptyList(),
        val dataStoreStocks: List<IntradayStock> = emptyList(),
        val dataStoreCachedAtMillis: Long = 0L,
        val recentSearches: List<RecentSearchEntity> = emptyList(),
        val screenerAlertIds: Set<String> = emptySet(),
        val activeScreenerAlertsEnabled: Boolean = true,
        val newStocksWatchlist: List<NewDetectedStockEntry> = emptyList(),
        val newStockAlertHistory: List<NewStockAlertNotificationItem> = emptyList(),
        val deletedBuiltInTabs: Set<GrowwScreenerTab> = emptySet(),
        val shareholdingPdfMap: Map<String, ShareholdingPdfMetric> = emptyMap(),
        val atlasSnapshot: AtlasLiveSnapshot = AtlasLiveSnapshot(),
        val isAtlasLiveSelected: Boolean = false
    )

    private val tabSelectionModeFlow = combine(
        atlasLiveSelectedFlow,
        allScreenersSelectedFlow,
        openedFromAllScreenersFlow
    ) { atlasSelected, allSelected, openedFromAll ->
        Triple(atlasSelected, allSelected, openedFromAll)
    }

    private val atlasSelectionFlow = combine(
        AtlasLiveAlertStore.state,
        tabSelectionModeFlow,
        qualityActiveStocksFlow,
        qualitySummaryFlow,
        qualityRefreshingFlow
    ) { atlasSnapshot, (atlasSelected, allSelected, openedFromAll), qActiveMap, qSummary, qRefreshing ->
        AtlasAndQualityBundle(
            atlasSnapshot = atlasSnapshot,
            isAtlasLiveSelected = atlasSelected,
            isAllScreenersSelected = allSelected,
            openedFromAllScreeners = openedFromAll,
            qualityActiveStocksBySymbol = qActiveMap,
            qualitySummary = qSummary,
            isRefreshingQuality = qRefreshing
        )
    }

    private data class AtlasAndQualityBundle(
        val atlasSnapshot: AtlasLiveSnapshot,
        val isAtlasLiveSelected: Boolean,
        val isAllScreenersSelected: Boolean,
        val openedFromAllScreeners: Boolean,
        val qualityActiveStocksBySymbol: Map<String, com.example.data.local.QualityFundamentalStock>,
        val qualitySummary: com.example.data.repository.MasterQualitySummary,
        val isRefreshingQuality: Boolean
    )

    @Volatile
    private var lastSafeUiState: ScreenerUiState = initialScreenerUiState

    private val throttledMarketVersionFlow: Flow<Long> = com.example.data.repository.AtomicMarketSnapshotHub.snapshot
        .map { it.dataVersion }
        .distinctUntilChanged()
        .conflate()
        .onEach { delay(750L) }

    val uiState: StateFlow<ScreenerUiState> = combine(
        marketAndPrefsFlow,
        atlasSelectionFlow,
        filterFlow,
        syncMetaFlow,
        combine(
            viewModeFlow,
            activeSavedIdFlow,
            throttledMarketVersionFlow.onStart { emit(0L) }
        ) { vm, id, version -> Triple(vm, id, version) }
    ) { bundle, aq, filters, syncMeta, (viewMode, activeSavedId, _) ->
      try {
        val atlasSnapshot = aq.atlasSnapshot
        val isAtlasLiveSelected = aq.isAtlasLiveSelected
        val isAllScreenersSelected = aq.isAllScreenersSelected
        val openedFromAllScreeners = aq.openedFromAllScreeners
        val qualityActiveStocksBySymbol = aq.qualityActiveStocksBySymbol
        val qualityActiveSymbols = qualityActiveStocksBySymbol.keys
        val qualitySummary = aq.qualitySummary
        val isRefreshingQuality = aq.isRefreshingQuality
        // Instant DataStore fallback: hydrate dashboard indices & stocks immediately before
        // Room or network responds so slow/intermittent connections still open instantaneously.
        val effectiveIndices = bundle.indices.ifEmpty { bundle.dataStoreIndices }
        // bundle.stocks is already deduplicated inside MarketRepository.buildDomainList();
        // avoid running ExchangeDeduplicator redundantly across 5,400+ stocks on every filter change.
        val rawEffectiveStocks = if (bundle.stocks.isNotEmpty()) {
            bundle.stocks
        } else {
            ExchangeDeduplicator.deduplicateDomainStocks(bundle.dataStoreStocks)
        }
        val pdfMap = bundle.shareholdingPdfMap
        val effectiveStocks = if (pdfMap.isEmpty()) {
            rawEffectiveStocks
        } else {
            rawEffectiveStocks.map { stock ->
                val metric = pdfMap[StockEnrichmentRepository.tickerKey(stock.metadata.symbol)]
                    ?: pdfMap[StockEnrichmentRepository.tickerKey(stock.metadata.ticker)]
                if (metric != null) stock.copy(shareholdingPdf = metric) else stock
            }
        }
        latestStocksForQuality = effectiveStocks

        val screenerUniverseStocks = effectiveStocks.filter { MarketRepository.isInScreenerUniverse(it) }
        val universeHash = MarketRepository.computeUniverseHash(screenerUniverseStocks)
        val pinnedSavedScreeners = com.example.domain.indicator.pinAndNormalizeMasterScreener(bundle.savedScreeners)
        val activeSavedScreener = activeSavedId?.let { id -> pinnedSavedScreeners.firstOrNull { it.id == id } }
        val activeBuiltInConfig = if (activeSavedId == null) bundle.builtInConfigs[filters.screenerTab] else null
        val isMasterActive = com.example.domain.indicator.isMasterQualityScreener(activeSavedScreener)
        val effectiveBasePoolMode = when {
            isMasterActive -> com.example.domain.model.ScreenerBasePool.FULL_UNIVERSE
            activeSavedScreener != null -> com.example.domain.model.ScreenerBasePool.normalize(activeSavedScreener.basePoolMode)
            activeBuiltInConfig != null -> com.example.domain.model.ScreenerBasePool.normalize(activeBuiltInConfig.basePoolMode)
            else -> com.example.domain.model.ScreenerBasePool.normalize(filters.basePoolMode)
        }
        val useMasterQualityPool = !isMasterActive &&
            effectiveBasePoolMode == com.example.domain.model.ScreenerBasePool.MASTER_QUALITY
        val evaluationStocks = when {
            isMasterActive -> {
                if (qualityActiveStocksBySymbol.isEmpty()) {
                    effectiveStocks
                } else {
                    effectiveStocks.map { live ->
                        val normSym = com.example.data.repository.MasterQualityRepository.normalizeSymbol(live.metadata.symbol)
                        val cached = qualityActiveStocksBySymbol[normSym]
                        com.example.data.repository.MasterQualityRepository.hydrateStockForMasterScan(live, cached)
                    }
                }
            }
            filters.query.isNotBlank() -> effectiveStocks
            useMasterQualityPool -> com.example.data.repository.MasterQualityRepository
                .filterAndOverlayCachedFundamentals(effectiveStocks, qualityActiveStocksBySymbol)
            filters.marketCapMin == MarketCapMinFilter.ALL -> effectiveStocks
            else -> screenerUniverseStocks
        }

        val evalCriteria = if (isMasterActive) {
            filters.copy(
                screenerTab = GrowwScreenerTab.INTRADAY,
                marketCapMin = MarketCapMinFilter.ALL,
                selectedPresets = emptySet(),
                selectedCaps = emptySet(),
                selectedSectors = emptySet(),
                selectedPriceRanges = emptySet(),
                selectedRsiZones = emptySet(),
                selectedMacdFilters = emptySet(),
                selectedChanges = emptySet(),
                selectedVolWeekAvgs = emptySet(),
                selected52WHighs = emptySet(),
                selected52WLows = emptySet(),
                selectedTsRatings = emptySet(),
                selectedFsRatings = emptySet()
            )
        } else {
            filters
        }

        val growFiltered = runCatching {
            ScreenerEvaluator.filterAndSort(evaluationStocks, evalCriteria, alreadyDeduplicated = true)
                .distinctBy { it.metadata.symbol.trim().uppercase(Locale.US) }
        }.onFailure { err ->
            if (err is CancellationException) throw err
            Log.w("ScreenerViewModel", "Screener filter evaluation error: ${err.message}")
        }.getOrElse { emptyList() }
        val matchedGroupsMap = if (isAtlasLiveSelected) {
            emptyMap()
        } else {
            runCatching {
                ScreenerEvaluator.computeMatchedGroupsBySymbol(growFiltered, evalCriteria.conditionConfig)
            }.getOrDefault(emptyMap())
        }

        val filtered = if (isAtlasLiveSelected) {
            if (atlasSnapshot.symbolsInOrder.isEmpty()) {
                emptyList()
            } else {
                val stockByNorm = HashMap<String, IntradayStock>(effectiveStocks.size)
                for (stock in effectiveStocks) {
                    val norm = ExchangeDeduplicator.normalizeTicker(stock.metadata.ticker, stock.metadata.symbol)
                    if (norm.isNotEmpty() && norm !in stockByNorm) {
                        stockByNorm[norm] = stock
                    }
                }
                val q = filters.query.trim().lowercase(Locale.US)
                val atlasStocks = atlasSnapshot.symbolsInOrder.mapNotNull { rawTicker ->
                    val norm = ExchangeDeduplicator.normalizeTicker(rawTicker, rawTicker)
                    stockByNorm[norm]
                }.let { list ->
                    if (q.isEmpty()) {
                        list
                    } else {
                        list.filter { s ->
                            s.metadata.ticker.lowercase(Locale.US).contains(q) ||
                                s.metadata.companyName.lowercase(Locale.US).contains(q) ||
                                s.metadata.sector.lowercase(Locale.US).contains(q)
                        }
                    }
                }
                val atlasSymKey: (IntradayStock) -> String = { it.metadata.symbol.trim().uppercase(Locale.US) }
                when (filters.sortOption) {
                    SortOption.CHANGE_DESC -> atlasStocks.sortedWith(
                        compareByDescending<IntradayStock> { it.changePercent }.thenBy(atlasSymKey)
                    )
                    SortOption.CHANGE_ASC -> atlasStocks.sortedWith(
                        compareBy<IntradayStock> { it.changePercent }.thenBy(atlasSymKey)
                    )
                    SortOption.PRICE_DESC -> atlasStocks.sortedWith(
                        compareByDescending<IntradayStock> { it.lastPrice }.thenBy(atlasSymKey)
                    )
                    SortOption.VOLUME_DESC -> atlasStocks.sortedWith(
                        compareByDescending<IntradayStock> { it.volume }.thenBy(atlasSymKey)
                    )
                    SortOption.VOL_WEEK_AVG_DESC -> atlasStocks.sortedWith(
                        compareByDescending<IntradayStock> { it.volumeVsWeekAvgPercent }.thenBy(atlasSymKey)
                    )
                    SortOption.VG_SCORE_DESC -> {
                        val mvgMap = com.example.data.repository.MasterVolumeGainerHub.snapshots.value
                        val mvgTf = com.example.data.repository.MasterVolumeGainerHub.globalTimeframe.value
                        atlasStocks.sortedWith(
                            compareBy<IntradayStock> {
                                com.example.data.repository.MasterVolumeGainerHub.resolve(mvgMap, it.metadata.symbol, mvgTf)?.score == null
                            }.thenByDescending {
                                com.example.data.repository.MasterVolumeGainerHub.resolve(mvgMap, it.metadata.symbol, mvgTf)?.score ?: -1
                            }.thenByDescending { it.volumeVsWeekAvgPercent }.thenBy(atlasSymKey)
                        )
                    }
                    SortOption.VG_1M_DESC,
                    SortOption.VG_5M_DESC,
                    SortOption.VG_10M_DESC,
                    SortOption.VG_15M_DESC,
                    SortOption.VG_30M_DESC,
                    SortOption.VG_1H_DESC,
                    SortOption.VG_D_DESC,
                    SortOption.VG_W_DESC -> {
                        val mvgTf = when (filters.sortOption) {
                            SortOption.VG_1M_DESC -> com.example.domain.indicator.MvgTimeframe.M1
                            SortOption.VG_5M_DESC -> com.example.domain.indicator.MvgTimeframe.M5
                            SortOption.VG_10M_DESC -> com.example.domain.indicator.MvgTimeframe.M10
                            SortOption.VG_15M_DESC -> com.example.domain.indicator.MvgTimeframe.M15
                            SortOption.VG_30M_DESC -> com.example.domain.indicator.MvgTimeframe.M30
                            SortOption.VG_1H_DESC -> com.example.domain.indicator.MvgTimeframe.H1
                            SortOption.VG_D_DESC -> com.example.domain.indicator.MvgTimeframe.D1
                            else -> com.example.domain.indicator.MvgTimeframe.W1
                        }
                        val mvgMap = com.example.data.repository.MasterVolumeGainerHub.snapshots.value
                        atlasStocks.sortedWith(
                            compareBy<IntradayStock> {
                                com.example.data.repository.MasterVolumeGainerHub.resolve(mvgMap, it.metadata.symbol, mvgTf)?.score == null
                            }.thenByDescending {
                                com.example.data.repository.MasterVolumeGainerHub.resolve(mvgMap, it.metadata.symbol, mvgTf)?.score ?: -1
                            }.thenByDescending { it.volumeVsWeekAvgPercent }.thenBy(atlasSymKey)
                        )
                    }
                    SortOption.TECH_SCORE_DESC -> atlasStocks.sortedWith(
                        compareByDescending<IntradayStock> {
                            com.example.data.repository.TechnicalScoreHub.getScore(it.metadata.symbol, "15m")?.score
                                ?: com.example.data.repository.TechnicalScoreHub.getScore(it.metadata.symbol, "1D")?.score
                                ?: it.technicals.technicalScore
                        }.thenBy(atlasSymKey)
                    )
                    SortOption.FUND_SCORE_DESC -> atlasStocks.sortedWith(
                        compareByDescending<IntradayStock> { it.fundamentalSummary.fundamentalScore }.thenBy(atlasSymKey)
                    )
                    SortOption.RETURN_SCORE_DESC -> atlasStocks.sortedWith(
                        compareByDescending<IntradayStock> { it.returnSummary.returnScore }.thenBy(atlasSymKey)
                    )
                    SortOption.RSI_DESC -> atlasStocks.sortedWith(
                        compareByDescending<IntradayStock> { it.technicals.rsi14 }.thenBy(atlasSymKey)
                    )
                    else -> atlasStocks.sortedBy(atlasSymKey)
                }
            }
        } else {
            growFiltered
        }.distinctBy { it.metadata.symbol.trim().uppercase(Locale.US) }

        latestVisibleScreenerSymbols = filtered.asSequence()
            .take(60)
            .map { it.metadata.symbol }
            .toCollection(HashSet(64))
        val livePinned = effectiveStocks.filter { it.metadata.symbol in bundle.watchlist }
        val livePinnedSymbols = livePinned.mapTo(HashSet()) { it.metadata.symbol }
        val offlineFallbackPinned = bundle.cachedWatchlist.filter {
            it.metadata.symbol in bundle.watchlist && it.metadata.symbol !in livePinnedSymbols
        }
        val pinned = (livePinned + offlineFallbackPinned).distinctBy { it.metadata.symbol }

        val entityUpdateMillis = effectiveStocks.maxOfOrNull { it.lastUpdatedMillis } ?: 0L
        val verifiedPollMillis = if (effectiveStocks.isNotEmpty() && !syncMeta.isOffline) {
            syncMeta.lastVerifiedPollMillis
        } else {
            0L
        }
        val latestUpdate = maxOf(entityUpdateMillis, verifiedPollMillis).takeIf { it > 0L }
            ?: bundle.dataStoreCachedAtMillis.takeIf { it > 0L }
            ?: bundle.cachedScreener?.syncedAtMillis
            ?: bundle.cachedWatchlist.maxOfOrNull { it.lastUpdatedMillis }
            ?: 0L
        val stillLoading = effectiveStocks.isEmpty() && !syncMeta.hasCompletedInitialSync

        val savedBaseline = if (activeSavedId != null) {
            bundle.savedScreeners.firstOrNull { it.id == activeSavedId }
                ?.toCriteria(query = filters.query)
        } else {
            bundle.builtInConfigs[filters.screenerTab]
                ?.toCriteria(query = filters.query)
                ?: defaultCriteriaForTab(filters.screenerTab, query = filters.query)
        }
        val isModified = savedBaseline != null && filters != savedBaseline

        val sectorSet = HashSet<String>(32)
        for (i in effectiveStocks.indices) {
            val sec = effectiveStocks[i].metadata.sector
            if (sec.isNotBlank()) sectorSet.add(sec)
        }
        val sectors = sectorSet.sorted()

        val (allScreenersSummaries, confluenceCounts) = if (isAllScreenersSelected && effectiveStocks.isNotEmpty()) {
            runCatching {
                computeAllScreenersDashboard(
                    effectiveStocks = effectiveStocks,
                    screenerUniverseStocks = screenerUniverseStocks,
                    qualityActiveStocksBySymbol = qualityActiveStocksBySymbol,
                    savedScreeners = pinnedSavedScreeners,
                    builtInConfigs = bundle.builtInConfigs,
                    deletedBuiltInTabs = bundle.deletedBuiltInTabs,
                    screenerAlertIds = bundle.screenerAlertIds
                )
            }.onFailure { err ->
                Log.w("ScreenerViewModel", "All Screeners dashboard compute error: ${err.message}")
            }.getOrDefault(emptyList<AllScreenerCardSummary>() to emptyMap())
        } else {
            emptyList<AllScreenerCardSummary>() to emptyMap()
        }

        ScreenerUiState(
            isLoading = stillLoading,
            isRefreshing = syncMeta.isRefreshing,
            isLiveFeed = syncMeta.isLiveFeed && bundle.stocks.isNotEmpty(),
            isOffline = syncMeta.isOffline,
            isAutoLiveEnabled = syncMeta.isAutoLiveEnabled,
            autoRefreshIntervalSec = syncMeta.autoRefreshIntervalSec,
            dataSaverEnabled = quoteHub?.dataSaverState?.value ?: prefsRepository.getCachedDataSaverEnabledSync(),
            isAfterHoursAutoEnabled = syncMeta.isAfterHoursAutoEnabled,
            isMarketOpen = syncMeta.isMarketOpen,
            statusMessage = syncMeta.statusMessage,
            actionFeedback = syncMeta.actionFeedback,
            lastSyncedMillis = latestUpdate,
            cachedScreenerSyncedMillis = bundle.cachedScreener?.syncedAtMillis
                ?: bundle.dataStoreCachedAtMillis,
            cachedScreenerSummary = bundle.cachedScreener?.let {
                "${it.screenerTitle}: ${it.totalMatchedCount} matched (${it.filterSummary})"
            },
            indices = effectiveIndices,
            allStocks = effectiveStocks,
            filteredStocks = filtered,
            availableSectors = sectors,
            watchlistStocks = pinned,
            watchlistSymbols = bundle.watchlist,
            filters = filters,
            viewMode = viewMode,
            savedScreeners = pinnedSavedScreeners,
            builtInConfigs = bundle.builtInConfigs,
            deletedBuiltInTabs = bundle.deletedBuiltInTabs,
            activeSavedScreenerId = activeSavedId,
            hasUnsavedChanges = isModified,
            isCloudSynced = syncMeta.isCloudSynced,
            cloudSyncError = syncMeta.cloudSyncError,
            universeStockCount = if (isMasterActive) effectiveStocks.size else screenerUniverseStocks.size,
            universeHash = universeHash,
            lastForceSyncSummary = syncMeta.lastForceSyncSummary,
            recentSearches = bundle.recentSearches,
            screenerAlertIds = bundle.screenerAlertIds,
            activeScreenerAlertsEnabled = bundle.activeScreenerAlertsEnabled,
            newStocksWatchlist = bundle.newStocksWatchlist,
            newStockAlertHistory = bundle.newStockAlertHistory,
            isAtlasLiveSelected = isAtlasLiveSelected,
            isAllScreenersSelected = isAllScreenersSelected,
            openedFromAllScreeners = openedFromAllScreeners,
            allScreenersSummaries = allScreenersSummaries,
            screenerConfluenceCounts = confluenceCounts,
            growScreenerStocks = growFiltered,
            atlasLiveSymbols = atlasSnapshot.symbolsInOrder,
            atlasWidgetsBySymbol = atlasSnapshot.widgetsBySymbol,
            qualityUniverseActiveSymbols = qualityActiveSymbols,
            qualityUniverseActiveCount = if (isMasterActive && filters.query.isBlank()) filtered.size else qualitySummary.activeCount,
            qualityUniverseDroppedCount = qualitySummary.removedCount,
            qualityUniverseLastScanDateIst = qualitySummary.lastRefreshedDate,
            isRefreshingQualityList = isRefreshingQuality,
            matchedGroupsBySymbol = matchedGroupsMap
        ).also { lastSafeUiState = it }
      } catch (e: CancellationException) {
          throw e
      } catch (e: Throwable) {
          Log.w("ScreenerViewModel", "Screener uiState combine error: ${e.message}")
          lastSafeUiState
      }
    }.flowOn(Dispatchers.Default)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = initialScreenerUiState
        )

    init {
        viewModelScope.launch(Dispatchers.IO) {
            // Hydrate fast local market snapshot off the main thread so Frame 1 never stalls.
            runCatching { marketDataCacheStore?.getCachedSnapshotSync() }
                .getOrNull()
                ?.let { fastSnapshotFlow.value = it }
            try {
                val savedBuiltIns = prefsRepository.builtInScreenerConfigs.first()
                latestBuiltInConfigs = savedBuiltIns
                val deletedBuiltIns = prefsRepository.deletedBuiltInTabs.first()
                latestDeletedBuiltInTabs = deletedBuiltIns
                val localTombstones = runCatching { prefsRepository.screenerTombstones.first() }
                    .getOrElse { prefsRepository.getCachedScreenerTombstonesSync() }
                latestScreenerTombstones = localTombstones
                val rawSavedList = prefsRepository.ensureMasterQualitySeeded {
                    com.example.domain.indicator.defaultMasterQualityScreener(System.currentTimeMillis())
                }
                val savedCustomList = com.example.domain.indicator.pinAndNormalizeMasterScreener(
                    rawSavedList.filterNot { screener ->
                        if (com.example.domain.indicator.isMasterQualityScreener(screener)) {
                            false
                        } else {
                            val tombTs = maxOf(
                                localTombstones[screener.id] ?: 0L,
                                localTombstones[CloudSyncRepository.sanitizeDocId(screener.id)] ?: 0L
                            )
                            screener.isDeleted || (tombTs > 0L && screener.updatedAtMillis <= tombTs)
                        }
                    }
                )
                latestSavedScreeners = savedCustomList
                val migration = prefsRepository.initializeDefaultOnAlertsIfNeeded()
                if (migration.didMigrate) {
                    if (migration.migratedSavedScreeners.isNotEmpty()) {
                        val migratedById = migration.migratedSavedScreeners
                            .filterNot { screener ->
                                val tombTs = maxOf(
                                    localTombstones[screener.id] ?: 0L,
                                    localTombstones[CloudSyncRepository.sanitizeDocId(screener.id)] ?: 0L
                                )
                                !com.example.domain.indicator.isMasterQualityScreener(screener) &&
                                    tombTs > 0L && screener.updatedAtMillis <= tombTs
                            }
                            .associateBy { it.id }
                        if (migratedById.isNotEmpty()) {
                            latestSavedScreeners = com.example.domain.indicator.pinAndNormalizeMasterScreener(
                                latestSavedScreeners.map { migratedById[it.id] ?: it }
                            )
                            migratedById.values.forEach { saved ->
                                pendingSavedUpserts[saved.id] = saved
                                syncScreenerToCloud(saved, isBuiltIn = false, preserveZeroUpdatedAt = true)
                            }
                        }
                    }
                }
                latestWatchlistSymbols = prefsRepository.watchlistSymbols.first()

                // Restore the last viewed saved screener from DataStore.
                // Prefer Dynamic Setups or Master Quality Screener (or All Screeners) instead of hidden legacy tabs.
                val lastSnapshot = fastSnapshotFlow.value
                    ?: runCatching { marketDataCacheStore?.cachedMarketSnapshot?.first() }.getOrNull()
                val restoredCustom = lastSnapshot?.activeSavedScreenerId?.let { id ->
                    savedCustomList.firstOrNull { it.id == id }
                } ?: savedCustomList.firstOrNull {
                    com.example.domain.indicator.isDynamicSetupsScreenerId(it.id) ||
                        it.name.equals("Dynamic Setups", ignoreCase = true)
                } ?: savedCustomList.firstOrNull {
                    com.example.domain.indicator.isMasterQualityScreener(it)
                } ?: savedCustomList.firstOrNull()
                if (restoredCustom != null) {
                    allScreenersSelectedFlow.value = false
                    activeSavedIdFlow.value = restoredCustom.id
                    filterFlow.update { current ->
                        restoredCustom.toCriteria(query = current.query)
                    }
                    quoteHub?.updateActiveTimeframe(restoredCustom.timeframe)
                } else {
                    activeSavedIdFlow.value = null
                    allScreenersSelectedFlow.value = true
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("ScreenerViewModel", "Startup state restoration error: ${e.message}")
            }
            runCatching { prefsRepository.migrateLegacyNewStocksWatchlistIntoAlertHistory() }
            // Let cached Room/DataStore frame paint before kicking off concurrent network sync
            delay(150L)
            refreshMarket(timeframe = filterFlow.value.timeframe, silent = false)
        }

        if (cloudSyncRepository != null && currentUserId != null) {
            viewModelScope.launch {
                com.example.GrowApplication.isAppInForegroundFlow
                    .collect { inForeground ->
                        if (inForeground) {
                            startRealtimeCloudSync(cloudSyncRepository, currentUserId)
                        } else {
                            cloudSyncJob?.cancel()
                            cloudSyncJob = null
                        }
                    }
            }
        }

        // Observe cached Master Quality Fundamental stock pool and trigger once-per-trading-day scan
        masterQualityRepository?.let { qRepo ->
            viewModelScope.launch(Dispatchers.IO) {
                qRepo.observeActiveBySymbol()
                    .catch { e -> Log.w("ScreenerViewModel", "Master Quality active pool stream error: ${e.message}") }
                    .collect { activeMap ->
                        qualityActiveStocksFlow.value = activeMap
                        quoteHub?.updateScreenerPoolSymbols(activeMap.keys)
                        if (activeMap.isNotEmpty()) {
                            kotlinx.coroutines.withContext(Dispatchers.Default) {
                                val ssUpdates = HashMap<String, com.example.domain.model.ShareholdingScoreSummary>(activeMap.size)
                                for ((sym, row) in activeMap) {
                                    val incomingSplits = listOfNotNull(
                                        row.promoterQoqPct?.takeIf { it.isFinite() },
                                        row.fiiQoqPct?.takeIf { it.isFinite() },
                                        row.diiQoqPct?.takeIf { it.isFinite() }
                                    ).size
                                    val existing = com.example.domain.indicator.UnifiedScoreEngine.getCached(sym)
                                    val existingSplits = existing?.ssSummary?.let { s ->
                                        listOfNotNull(s.promoterQoqPct, s.fiiQoqPct, s.diiQoqPct).size
                                    } ?: 0
                                    if (existing != null && existing.ssScore != null && incomingSplits < existingSplits) {
                                        continue
                                    }
                                    val summary = com.example.domain.indicator.UnifiedScoreEngine.evaluateShareholdingSummary(
                                        promoterLatestPct = row.promoterHolding,
                                        promoterQoqPct = row.promoterQoqPct,
                                        fiiLatestPct = row.fiiHolding,
                                        fiiQoqPct = row.fiiQoqPct,
                                        diiLatestPct = row.diiHolding,
                                        diiQoqPct = row.diiQoqPct,
                                        pdfLatestPct = row.pdfLatestPct,
                                        pdfQoqPct = row.pdfQoqPct
                                    )
                                    if (summary.hasData) {
                                        ssUpdates[sym] = summary
                                    }
                                }
                                if (ssUpdates.isNotEmpty()) {
                                    com.example.domain.indicator.UnifiedScoreEngine.publishShareholdingUpdates(ssUpdates)
                                }
                            }
                        }
                    }
            }
            viewModelScope.launch(Dispatchers.IO) {
                qRepo.observeSummary()
                    .catch { e -> Log.w("ScreenerViewModel", "Master Quality summary stream error: ${e.message}") }
                    .collect { summary ->
                        qualitySummaryFlow.value = summary
                        com.example.data.repository.SyncDiagnosticsStore.updateCounts(
                            mqActiveCount = summary.activeCount
                        )
                    }
            }
            viewModelScope.launch(Dispatchers.IO) {
                // Defer heavy universe scoring & daily backfill so cold launch renders cached UI first
                delay(1_200L)
                combine(
                    marketRepository.observeStocks(),
                    prefsRepository.savedScreeners.onStart { emit(emptyList()) },
                    enrichmentRepository?.shareholdingPdfBySymbol ?: flowOf(emptyMap())
                ) { stocks, saved, pdfMap -> Triple(stocks, saved, pdfMap) }
                    .conflate()
                    .catch { e -> Log.w("ScreenerViewModel", "Master Quality daily scan trigger error: ${e.message}") }
                    .collect { (rawStocks, saved, pdfMap) ->
                        if (rawStocks.isNotEmpty()) {
                            val stocks = if (pdfMap.isEmpty()) {
                                rawStocks
                            } else {
                                rawStocks.map { stock ->
                                    val metric = pdfMap[StockEnrichmentRepository.tickerKey(stock.metadata.symbol)]
                                        ?: pdfMap[StockEnrichmentRepository.tickerKey(stock.metadata.ticker)]
                                    if (metric != null) stock.copy(shareholdingPdf = metric) else stock
                                }
                            }
                            // Keep the shared in-memory StockScores map in sync on Dispatchers.Default
                            // (FS is memoized by payload hash+timestamp so repeated emissions are near-instant).
                            runCatching {
                                com.example.domain.indicator.UnifiedScoreEngine.computeBatch(stocks)
                            }.onFailure { err ->
                                if (err is CancellationException) throw err
                                Log.w("ScreenerViewModel", "Unified score batch compute error: ${err.message}")
                            }
                            val masterScreener = com.example.data.repository.MasterQualityRepository
                                .resolveMasterScreener(saved)
                            var reevalNeeded = false
                            val updated = runCatching {
                                val runOneTimeRecalc = !didReevalFsFromCacheThisSession
                                if (runOneTimeRecalc) {
                                    didReevalFsFromCacheThisSession = true
                                    qRepo.recalculateAllCachedScores(stocks)
                                    // Local 0-byte derivation + off-market-hours daily backfill
                                    qRepo.backfillMissingGrowthCells(
                                        liveStocks = stocks,
                                        allowNetwork = false
                                    )
                                    qRepo.backfillMissingReturn3Y(
                                        liveStocks = stocks,
                                        snapshotDao = marketRepository.getSnapshotDao(),
                                        offlineCacheDao = marketRepository.getOfflineCacheDao(),
                                        allowNetwork = false,
                                        onPersistedSnapshotPerf3Y = { sym, perf3Y ->
                                            marketRepository.updateCachedPerf3y(sym, perf3Y)
                                        }
                                    )
                                }
                                if (stocks.size < com.example.data.repository.MasterQualityRepository.MIN_SAFE_UNIVERSE_COUNT) {
                                    null
                                } else {
                                    qRepo.runDailyScanIfNeeded(
                                        screener = masterScreener,
                                        stocks = stocks,
                                        forceRefresh = false
                                    )?.also {
                                        qRepo.backfillMissingGrowthCells(
                                            liveStocks = stocks,
                                            allowNetwork = true
                                        )
                                        qRepo.backfillMissingReturn3Y(
                                            liveStocks = stocks,
                                            snapshotDao = marketRepository.getSnapshotDao(),
                                            offlineCacheDao = marketRepository.getOfflineCacheDao(),
                                            allowNetwork = true,
                                            onPersistedSnapshotPerf3Y = { sym, perf3Y ->
                                                marketRepository.updateCachedPerf3y(sym, perf3Y)
                                            }
                                        )
                                    } ?: if (runOneTimeRecalc) {
                                        reevalNeeded = true
                                        if (stocks.count { it.returnSummary.return3Y == null } > 50) {
                                            qRepo.backfillMissingReturn3Y(
                                                liveStocks = stocks,
                                                snapshotDao = marketRepository.getSnapshotDao(),
                                                offlineCacheDao = marketRepository.getOfflineCacheDao(),
                                                allowNetwork = true,
                                                onPersistedSnapshotPerf3Y = { sym, perf3Y ->
                                                    marketRepository.updateCachedPerf3y(sym, perf3Y)
                                                }
                                            )
                                        }
                                        qRepo.reevaluateFromCache(
                                            screener = masterScreener,
                                            stocks = stocks
                                        )
                                    } else null
                                }
                            }.getOrNull()
                            if (updated != null) {
                                qualitySummaryFlow.value = updated
                                val cloudGateOpen = cloudSyncRepository == null ||
                                    currentUserId == null ||
                                    hasReceivedInitialCloudMqSnapshot
                                if (!reevalNeeded && updated.activeCount > 1 && cloudGateOpen) {
                                    syncMasterQualitySymbolsToCloud(updated.lastRefreshedDate, updated.lastEvaluatedAtMillis)
                                } else if (!reevalNeeded && updated.activeCount > 1) {
                                    com.example.data.repository.SyncDiagnosticsStore.logWarn(
                                        "Deferred startup MQ push until initial cloud snapshot arrives (localActive=${updated.activeCount})"
                                    )
                                }
                            }
                        }
                    }
            }
        }

        // Track portfolio and price-alert symbols so 3s live quotes trigger alerts immediately
        viewModelScope.launch {
            prefsRepository.portfolioHoldings
                .catch { e -> Log.w("ScreenerViewModel", "Portfolio holdings stream error: ${e.message}") }
                .collect { holdings ->
                    latestPortfolioSymbols = holdings.mapTo(HashSet(holdings.size)) { it.symbol }
                }
        }
        viewModelScope.launch {
            prefsRepository.priceAlerts
                .catch { e -> Log.w("ScreenerViewModel", "Price alerts stream error: ${e.message}") }
                .collect { alerts ->
                    latestAlertSymbols = alerts.asSequence()
                        .filter { it.isEnabled && !it.isTriggered }
                        .map { it.symbol }
                        .toCollection(HashSet())
                }
        }

        // Keep active screener snapshot persisted so background WorkManager evaluates the exact active screener.
        viewModelScope.launch {
            combine(
                filterFlow,
                activeSavedIdFlow,
                prefsRepository.savedScreeners,
                prefsRepository.activeScreenerNewStockAlertsEnabled
            ) { filters, activeSavedId, savedList, activeEnabled ->
                if (!activeEnabled) {
                    null
                } else {
                    val activeName = activeSavedId?.let { id ->
                        savedList.firstOrNull { it.id == id }?.name
                    } ?: latestBuiltInConfigs[filters.screenerTab]?.name?.trim()?.takeIf { it.isNotEmpty() }
                        ?: filters.screenerTab.label
                    filters.toSavedScreener(
                        id = ScreenerNewStockAlertTracker.ACTIVE_SCREENER_ALERT_ID,
                        name = activeName,
                        createdAtMillis = 0L
                    )
                }
            }
                .distinctUntilChanged()
                .catch { e -> Log.w("ScreenerViewModel", "Active screener snapshot error: ${e.message}") }
                .collect { snapshot ->
                    if (snapshot != null) {
                        runCatching { prefsRepository.saveActiveScreenerSnapshot(snapshot) }
                    }
                }
        }

        // Persistent new-stock alert monitor: detects newly appearing stocks across armed saved screeners
        // and the active screener during live Indian market hours without duplicating alerts across restarts
        // or background WorkManager checks. Saves newly detected stocks into New Stocks Watchlist & History
        // and triggers audible phone notifications.
        if (quoteHub != null) {
            viewModelScope.launch {
                prefsRepository.screenerAlertIds
                    .catch { e ->
                        Log.w("ScreenerViewModel", "Screener alert ids stream error: ${e.message}")
                    }
                    .collect { alertIds ->
                        latestScreenerAlertIds = alertIds
                    }
            }
            viewModelScope.launch {
                quoteHub.newStockAlertEvents
                    .collect { event ->
                        if (event.newStocks.isEmpty()) return@collect
                        if (event.screenerId != ScreenerNewStockAlertTracker.ACTIVE_SCREENER_ALERT_ID) {
                            val top = event.newStocks.first()
                            val pctText = Formatters.formatSignedPercent(top.changePercent)
                            val msg = if (event.newStocks.size == 1) {
                                val priceText = "₹${Formatters.formatNumber(top.lastPrice)}"
                                "Alert • ${event.screenerName}: ${top.metadata.ticker} $priceText ($pctText)"
                            } else {
                                "Alert • ${event.screenerName}: ${top.metadata.ticker} ($pctText) + ${event.newStocks.size - 1} more matched"
                            }
                            _alertToastEvents.tryEmit(msg)
                        }
                    }
            }
        } else viewModelScope.launch(Dispatchers.Default) {
            data class AlertMonitorInput(
                val stocks: List<IntradayStock>,
                val savedScreeners: List<SavedScreener>,
                val builtInConfigs: Map<GrowwScreenerTab, SavedScreener>,
                val deletedBuiltInTabs: Set<GrowwScreenerTab>,
                val alertIds: Set<String>
            )

            val enrichedAlertStocksFlow: Flow<List<IntradayStock>> = combine(
                marketRepository.observeStocks(),
                enrichmentRepository?.shareholdingPdfBySymbol ?: flowOf(emptyMap())
            ) { stocks, pdfMap ->
                if (pdfMap.isEmpty() || stocks.isEmpty()) {
                    stocks
                } else {
                    stocks.map { stock ->
                        val metric = pdfMap[StockEnrichmentRepository.tickerKey(stock.metadata.symbol)]
                            ?: pdfMap[StockEnrichmentRepository.tickerKey(stock.metadata.ticker)]
                        if (metric != null) stock.copy(shareholdingPdf = metric) else stock
                    }
                }
            }

            combine(
                enrichedAlertStocksFlow,
                prefsRepository.savedScreeners,
                prefsRepository.builtInScreenerConfigs,
                prefsRepository.deletedBuiltInTabs,
                prefsRepository.screenerAlertIds
            ) { stocks, savedScreeners, builtInConfigs, deletedBuiltInTabs, alertIds ->
                latestScreenerAlertIds = alertIds
                AlertMonitorInput(
                    stocks = stocks,
                    savedScreeners = savedScreeners,
                    builtInConfigs = builtInConfigs,
                    deletedBuiltInTabs = deletedBuiltInTabs,
                    alertIds = alertIds
                )
            }
                .catch { e ->
                    Log.w("ScreenerViewModel", "Screener alert monitor stream error: ${e.message}")
                }
                .collect { input ->
                    val nowMillis = System.currentTimeMillis()
                    val hasFreshLiveQuotes = input.stocks.any {
                        !it.isFromCache && (nowMillis - it.lastUpdatedMillis) < 15L * 60L * 1000L
                    }
                    if (input.stocks.isEmpty() ||
                        !MarketHoursUtil.isIndianMarketOpen(nowMillis) ||
                        !hasFreshLiveQuotes
                    ) {
                        return@collect
                    }

                    // Monitor ONLY built-in or saved screeners where the per-screener alarm toggle is explicitly enabled.
                    val monitoredList = buildList<Pair<String, Pair<String, ScreenerCriteria>>> {
                        for (tab in GrowwScreenerTab.entries) {
                            if (tab in input.deletedBuiltInTabs) continue
                            val builtInId = ScreenerNewStockAlertTracker.builtInAlertId(tab)
                            if (builtInId in input.alertIds) {
                                val config = input.builtInConfigs[tab]
                                val name = config?.name?.trim()?.takeIf { it.isNotEmpty() } ?: tab.label
                                val criteria = config?.toCriteria() ?: defaultCriteriaForTab(tab)
                                add(builtInId to (name to criteria))
                            }
                        }
                        for (saved in input.savedScreeners) {
                            if (!saved.isDeleted &&
                                !com.example.domain.indicator.isMasterQualityScreener(saved) &&
                                saved.id in input.alertIds
                            ) {
                                add(saved.id to (saved.name to saved.toCriteria()))
                            }
                        }
                    }

                    if (monitoredList.isEmpty()) return@collect

                    val seenBaselines = runCatching {
                        prefsRepository.screenerAlertSeenBaselines.first()
                    }.getOrElse { emptyMap() }.toMutableMap()

                    var baselinesChanged = false
                    val watchlistAdditions = ArrayList<NewDetectedStockEntry>()
                    val historyAdditions = ArrayList<NewStockAlertNotificationItem>()
                    val newStockEvents = ArrayList<ScreenerNewStockEvent>()
                    val toastMessages = ArrayList<String>()

                    for ((screenerId, nameAndCriteria) in monitoredList) {
                        val (screenerName, criteria) = nameAndCriteria
                        val matches = runCatching {
                            // observeStocks() is already deduplicated in MarketRepository.buildDomainList()
                            ScreenerEvaluator.filterAndSort(input.stocks, criteria, alreadyDeduplicated = true)
                        }.getOrElse { emptyList() }
                        freshlyArmedScreenerIds.remove(screenerId)

                        val diff = ScreenerNewStockAlertTracker.diffNewStocks(
                            currentMatches = matches,
                            previousBaseline = seenBaselines[screenerId],
                            nowMillis = nowMillis,
                            criteriaHash = ScreenerNewStockAlertTracker.stableCriteriaHash(criteria)
                        )
                        if (seenBaselines[screenerId] != diff.updatedBaseline) {
                            seenBaselines[screenerId] = diff.updatedBaseline
                            baselinesChanged = true
                        }

                        val tradingDayKey = ScreenerNewStockAlertTracker.istTradingDayKey(nowMillis)
                        val dedupedNewMatches = diff.newMatches.distinctBy { stock ->
                            ScreenerNewStockAlertTracker.alertDedupKey(
                                symbol = stock.metadata.symbol,
                                screenerId = screenerId,
                                tradingDateKey = tradingDayKey
                            )
                        }
                        if (dedupedNewMatches.isNotEmpty()) {
                            val matchedGroupsBySym = ScreenerEvaluator.computeMatchedGroupsBySymbol(
                                stocks = dedupedNewMatches,
                                cfg = criteria.conditionConfig
                            )
                            watchlistAdditions.addAll(
                                ScreenerNewStockAlertTracker.toDetectedWatchlistEntries(
                                    screenerId = screenerId,
                                    screenerName = screenerName,
                                    newStocks = dedupedNewMatches,
                                    detectedAtMillis = nowMillis,
                                    matchedGroupsBySymbol = matchedGroupsBySym
                                )
                            )
                            historyAdditions.addAll(
                                ScreenerNewStockAlertTracker.toNotificationHistoryItems(
                                    screenerId = screenerId,
                                    screenerName = screenerName,
                                    newStocks = dedupedNewMatches,
                                    detectedAtMillis = nowMillis,
                                    matchedGroupsBySymbol = matchedGroupsBySym
                                )
                            )
                            newStockEvents.add(
                                ScreenerNewStockEvent(
                                    screenerId = screenerId,
                                    screenerName = screenerName,
                                    newStocks = dedupedNewMatches,
                                    detectedAtMillis = nowMillis
                                )
                            )
                            if (screenerId != ScreenerNewStockAlertTracker.ACTIVE_SCREENER_ALERT_ID) {
                                val top = dedupedNewMatches.first()
                                val pctText = Formatters.formatSignedPercent(top.changePercent)
                                val msg = if (dedupedNewMatches.size == 1) {
                                    val priceText = "₹${Formatters.formatNumber(top.lastPrice)}"
                                    "Alert • $screenerName: ${top.metadata.ticker} $priceText ($pctText)"
                                } else {
                                    "Alert • $screenerName: ${top.metadata.ticker} ($pctText) + ${dedupedNewMatches.size - 1} more matched"
                                }
                                toastMessages.add(msg)
                            }
                        }
                    }

                    val validIds = monitoredList.mapTo(HashSet()) { it.first }
                    if (seenBaselines.keys.retainAll(validIds)) {
                        baselinesChanged = true
                    }

                    if (baselinesChanged) {
                        runCatching { prefsRepository.saveScreenerAlertSeenBaselines(seenBaselines) }
                    }
                    if (watchlistAdditions.isNotEmpty()) {
                        runCatching { prefsRepository.addNewDetectedStocks(watchlistAdditions) }
                    }
                    if (historyAdditions.isNotEmpty()) {
                        val updatedHistory = runCatching {
                            prefsRepository.recordNewStockAlertNotifications(historyAdditions)
                        }.getOrDefault(emptyList())
                        val syncRepo = cloudSyncRepository
                        val uid = currentUserId
                        if (syncRepo != null && uid != null && updatedHistory.isNotEmpty()) {
                            runCatching { syncRepo.upsertAlertHistoryEntries(uid, updatedHistory) }
                        }
                    }
                    newStockEvents.forEach { event ->
                        _newStockAlertEvents.emit(event)
                    }
                    toastMessages.forEach { message ->
                        _alertToastEvents.tryEmit(message)
                    }
                }
        }

        // Real-time Chartink Atlas Dashboard live alert listener:
        // Whenever a new live stock enters an unmuted Atlas widget table, resolve its live quote
        // (fetching immediately if needed), log to New Stocks Watchlist & Grow Notification Drawer
        // (incrementing the bell badge), and dispatch an audible push notification.
        viewModelScope.launch(Dispatchers.IO) {
            AtlasLiveAlertStore.newStockEvents.collect { atlasEvent ->
                try {
                    val currentStocks = uiState.value.allStocks
                    val byNorm = HashMap<String, IntradayStock>(currentStocks.size)
                    for (s in currentStocks) {
                        val norm = ExchangeDeduplicator.normalizeTicker(s.metadata.ticker, s.metadata.symbol)
                        if (norm.isNotEmpty() && norm !in byNorm) {
                            byNorm[norm] = s
                        }
                    }

                    val matchedStocks = ArrayList<IntradayStock>(atlasEvent.newSymbols.size)
                    val missingNseSymbols = LinkedHashSet<String>()
                    for (rawTicker in atlasEvent.newSymbols) {
                        val norm = ExchangeDeduplicator.normalizeTicker(rawTicker, rawTicker)
                        val found = byNorm[norm]
                        if (found != null) {
                            matchedStocks.add(found)
                        } else if (norm.isNotEmpty()) {
                            missingNseSymbols.add("$norm.NS")
                        }
                    }

                    if (missingNseSymbols.isNotEmpty()) {
                        val fetched = runCatching {
                            marketRepository.refreshSymbolsFast(
                                symbols = missingNseSymbols,
                                forceRefresh = true
                            )
                        }.getOrElse { emptyList() }
                        matchedStocks.addAll(fetched)
                        val resolvedNorms = fetched.mapTo(HashSet()) {
                            ExchangeDeduplicator.normalizeTicker(it.metadata.ticker, it.metadata.symbol)
                        }
                        for (sym in missingNseSymbols) {
                            val normTicker = ExchangeDeduplicator.normalizeTicker(sym.substringBefore('.'), sym)
                            if (normTicker.isNotEmpty() && normTicker !in resolvedNorms) {
                                matchedStocks.add(
                                    createMinimalDetectedAtlasStock(
                                        symbol = sym,
                                        ticker = normTicker,
                                        detectedAtMillis = atlasEvent.detectedAtMillis
                                    )
                                )
                            }
                        }
                    }

                    if (matchedStocks.isEmpty()) return@collect

                    val safeWidgetSlug = atlasEvent.widgetName
                        .lowercase(Locale.US)
                        .replace(Regex("[^a-z0-9]+"), "_")
                        .trim('_')
                        .ifEmpty { "widget" }
                    val screenerId = "atlas_$safeWidgetSlug"
                    val screenerName = "Atlas • ${atlasEvent.widgetName}"

                    val watchlistEntries = ScreenerNewStockAlertTracker.toDetectedWatchlistEntries(
                        screenerId = screenerId,
                        screenerName = screenerName,
                        newStocks = matchedStocks,
                        detectedAtMillis = atlasEvent.detectedAtMillis
                    )
                    val historyItems = ScreenerNewStockAlertTracker.toNotificationHistoryItems(
                        screenerId = screenerId,
                        screenerName = screenerName,
                        newStocks = matchedStocks,
                        detectedAtMillis = atlasEvent.detectedAtMillis
                    )
                    runCatching { prefsRepository.addNewDetectedStocks(watchlistEntries) }
                    val updatedAtlasHistory = runCatching {
                        prefsRepository.recordNewStockAlertNotifications(historyItems)
                    }.getOrDefault(emptyList())
                    val syncRepo = cloudSyncRepository
                    val uid = currentUserId
                    if (syncRepo != null && uid != null && updatedAtlasHistory.isNotEmpty()) {
                        runCatching { syncRepo.upsertAlertHistoryEntries(uid, updatedAtlasHistory) }
                    }

                    _newStockAlertEvents.tryEmit(
                        ScreenerNewStockEvent(
                            screenerId = screenerId,
                            screenerName = screenerName,
                            newStocks = matchedStocks,
                            detectedAtMillis = atlasEvent.detectedAtMillis
                        )
                    )
                    val top = matchedStocks.first()
                    val pctText = Formatters.formatSignedPercent(top.changePercent)
                    val msg = if (matchedStocks.size == 1) {
                        "Atlas Alert (${atlasEvent.widgetName}): ${top.metadata.ticker} ₹${Formatters.formatNumber(top.lastPrice)} ($pctText)"
                    } else {
                        "Atlas Alert (${atlasEvent.widgetName}): ${top.metadata.ticker} ($pctText) + ${matchedStocks.size - 1} more"
                    }
                    _alertToastEvents.tryEmit(msg)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w("ScreenerViewModel", "Atlas alert stream error: ${e.message}")
                }
            }
        }

        // Sync persisted Grow fast auto-refresh preferences from DataStore
        viewModelScope.launch {
            combine(
                prefsRepository.growAutoRefreshEnabled,
                prefsRepository.growAutoRefreshIntervalSec,
                prefsRepository.growAutoRefreshAfterHours
            ) { enabled, intervalSec, afterHours ->
                Triple(enabled, intervalSec, afterHours)
            }.distinctUntilChanged()
                .catch { e -> Log.w("ScreenerViewModel", "Auto-refresh prefs stream error: ${e.message}") }
                .collect { (enabled, intervalSec, afterHours) ->
                    syncMetaFlow.update {
                        it.copy(
                            isAutoLiveEnabled = enabled,
                            autoRefreshIntervalSec = intervalSec,
                            isAfterHoursAutoEnabled = afterHours
                        )
                    }
                }
        }

        // Dedicated real-time index sync service for NIFTY 50, SENSEX, BANK NIFTY, and INDIA VIX.
        // Pauses automatically when the app is backgrounded to eliminate idle battery & data burn,
        // and refreshes immediately on returning to foreground.
        viewModelScope.launch {
            refreshIndicesSafely()
            combine(
                syncMetaFlow.map { Triple(it.isAutoLiveEnabled, it.autoRefreshIntervalSec, it.isAfterHoursAutoEnabled) }
                    .distinctUntilChanged(),
                com.example.GrowApplication.isActivePollingAllowedFlow
            ) { triple, inForeground ->
                triple to inForeground
            }.distinctUntilChanged()
                .collectLatest { (triple, inForeground) ->
                    if (!inForeground) return@collectLatest
                    val (enabled, intervalSec, afterHours) = triple
                    val liveDelayMs = (intervalSec.coerceIn(5, 60)) * 1_000L
                    var lastIndexRefreshMillis = System.currentTimeMillis()
                    if (MarketHoursUtil.isIndianMarketOpen() || uiState.value.indices.isEmpty()) {
                        refreshIndicesSafely()
                        lastIndexRefreshMillis = System.currentTimeMillis()
                    }
                    while (isActive) {
                        val marketOpen = MarketHoursUtil.isIndianMarketOpen()
                        val waitMs = if (enabled && (marketOpen || afterHours)) liveDelayMs else 60_000L
                        delay(waitMs)
                        val now = System.currentTimeMillis()
                        val stillOpen = MarketHoursUtil.isIndianMarketOpen(now)
                        val currentIndices = uiState.value.indices
                        val isEmpty = currentIndices.isEmpty()
                        if ((enabled && (stillOpen || afterHours)) || isEmpty) {
                            refreshIndicesSafely()
                            lastIndexRefreshMillis = System.currentTimeMillis()
                        }
                    }
                }
        }

        // Sync active timeframe & auto-live flags into the single app-wide QuoteHub
        // (all Fast-Lane 3s quote polling is owned exclusively by QuoteHub; no duplicate VM loop).
        if (quoteHub != null) {
            viewModelScope.launch {
                combine(
                    syncMetaFlow.map { Triple(it.isAutoLiveEnabled, it.isAfterHoursAutoEnabled, it.isOffline) }
                        .distinctUntilChanged(),
                    filterFlow.map { it.timeframe }.distinctUntilChanged()
                ) { meta, tf -> meta to tf }
                    .collect { (meta, tf) ->
                        quoteHub.updateSyncPreferences(
                            isAutoLiveEnabled = meta.first,
                            isAfterHoursAutoEnabled = meta.second,
                            isOffline = meta.third
                        )
                        quoteHub.updateActiveTimeframe(tf)
                    }
            }

            // Keep market-open UI badge & verified sync clock up to date when QuoteHub completes live polls
            viewModelScope.launch {
                quoteHub.lastPollMillis.collect { polledAt ->
                    if (polledAt > 0L) {
                        val open = MarketHoursUtil.isIndianMarketOpen(polledAt)
                        syncMetaFlow.update { current ->
                            current.copy(
                                isMarketOpen = open,
                                lastVerifiedPollMillis = maxOf(current.lastVerifiedPollMillis, polledAt)
                            )
                        }
                    }
                }
            }
        }

        // Hydrate any Chartink Atlas live symbols whenever Atlas Live mode is active and symbols change
        viewModelScope.launch {
            combine(
                AtlasLiveAlertStore.state.map { it.symbolsInOrder }.distinctUntilChanged(),
                atlasLiveSelectedFlow
            ) { symbols, isAtlasSelected ->
                if (isAtlasSelected) symbols else emptyList()
            }
                .distinctUntilChanged()
                .collectLatest { atlasSymbols ->
                    if (atlasSymbols.isNotEmpty() && !syncMetaFlow.value.isOffline) {
                        val normalized = atlasSymbols.asSequence()
                            .map { it.trim().uppercase(Locale.US) }
                            .filter { it.isNotEmpty() }
                            .map { if (it.contains('.')) it else "$it.NS" }
                            .take(40)
                            .toList()
                        refreshPrioritySymbols(normalized, forceRefresh = true)
                    }
                }
        }

        // Universe sweeps are now owned solely by QuoteHub (single source of truth) to avoid
        // duplicate polling loops and keep mobile data strictly under budget.

        // Immediate Fast-Lane promotion into QuoteHub whenever visible screener results change
        // (tab switch, filter edit, search, or a Slow-Lane scan discovering a new match).
        viewModelScope.launch {
            var previousVisibleSet = emptySet<String>()
            uiState
                .map { state ->
                    state.filteredStocks.asSequence()
                        .take(FAST_LANE_VISIBLE_SCREENER_LIMIT)
                        .map { it.metadata.symbol }
                        .toList()
                }
                .distinctUntilChanged()
                .collectLatest { visibleSymbols ->
                    if (visibleSymbols.isEmpty()) {
                        previousVisibleSet = emptySet()
                        quoteHub?.updateScreenerVisibleSymbols(emptySet())
                        return@collectLatest
                    }
                    val newlyMatched = if (previousVisibleSet.isNotEmpty()) {
                        visibleSymbols.filter { it !in previousVisibleSet }
                    } else {
                        emptyList()
                    }
                    previousVisibleSet = visibleSymbols.toSet()

                    if (newlyMatched.isNotEmpty()) {
                        marketRepository.promoteToFastLane(newlyMatched)
                    }
                    quoteHub?.updateScreenerVisibleSymbols(visibleSymbols)

                    if (syncMetaFlow.value.isOffline) return@collectLatest
                    delay(120L)
                    if (quoteHub != null) {
                        quoteHub.triggerImmediatePoll(
                            extraSymbols = visibleSymbols,
                            forceRefresh = newlyMatched.isNotEmpty()
                        )
                    } else {
                        val combinedFastSet = buildFastLaneVisibleSymbols(extraVisible = visibleSymbols)
                        runCatching {
                            marketRepository.pollFastLaneQuotes(
                                visibleSymbols = combinedFastSet,
                                timeframe = filterFlow.value.timeframe,
                                forceRefresh = newlyMatched.isNotEmpty()
                            )
                        }.onFailure { err ->
                            if (err is CancellationException) throw err
                            Log.w("ScreenerViewModel", "Visible screener Fast Lane overlay error: ${err.message}")
                        }
                    }
                }
        }

        // On-demand remote search resolution for newly listed, IPO, or unindexed stocks
        // (e.g., > ₹1,000 Cr listings truncated from batch scans or missing in local cache).
        viewModelScope.launch {
            filterFlow
                .map { it.query.trim() }
                .distinctUntilChanged()
                .collectLatest { q ->
                    if (q.length < 2 || syncMetaFlow.value.isOffline) return@collectLatest
                    delay(280L)
                    runCatching {
                        withTimeoutOrNull(5_500L) {
                            marketRepository.searchAndResolveStocks(
                                rawQuery = q,
                                timeframe = filterFlow.value.timeframe
                            )
                        }
                    }.onFailure { err ->
                        if (err is CancellationException) throw err
                        Log.w("ScreenerViewModel", "Remote stock search resolution failed: ${err.message}")
                    }
                }
        }

        // On-demand multi-timeframe OHLC candle hydration for Price Indicators, Volume, Price/MA, and custom MA Cross.
        // Prioritizes stocks that actually pass fast scanner criteria (Market Cap, Volume, Tech/Fund Score, 52W, MA)
        // so matching mid/small-cap stocks hydrate first instead of showing 0/5463 while only mega-caps hydrate.
        // Uses a managed hydrationJob so 5-second live price ticks never cancel in-progress Yahoo OHLC chunks.
        @OptIn(ExperimentalCoroutinesApi::class)
        viewModelScope.launch {
            filterFlow
                .map { f ->
                    val cfg = f.conditionConfig
                    val groupActiveInstances = if (cfg.hasFilterGroups()) {
                        cfg.allEnabledInstances()
                    } else {
                        emptyList()
                    }
                    val needsIntraday = if (cfg.hasFilterGroups()) {
                        groupActiveInstances.any { inst ->
                            val sec = inst.toSectionConfig()
                            when (inst.type) {
                                ScreenerConditionType.PRICE_INDICATORS -> sec.priceIndicatorRules.any {
                                    it.enabled && (
                                        (it.left.timeframe.isIntraday && it.left.timeframe != PriceIndicatorTimeframe.M1) ||
                                        (it.right.timeframe.isIntraday && it.right.timeframe != PriceIndicatorTimeframe.M1)
                                    )
                                }
                                ScreenerConditionType.VOLUME -> sec.volumeRules.any { it.enabled && it.timeframe.isIntraday }
                                ScreenerConditionType.VOLUME_SMA -> sec.volumeSmaRules.any { it.enabled && it.timeframe.isIntraday }
                                ScreenerConditionType.PRICE_VS_MA -> sec.priceVsMaRules.any { it.enabled && it.timeframe.isIntraday }
                                ScreenerConditionType.MA_CROSS -> sec.maCrossRules.any {
                                    it.enabled && it.isDynamicFormula() && it.timeframe.isIntraday
                                }
                                else -> false
                            }
                        }
                    } else {
                        val activePriceIndRules = cfg.priceIndicatorRules.filter { it.enabled }
                        val activeVolumeRules = cfg.volumeRules.filter { it.enabled }
                        val activeVolumeSmaRules = cfg.volumeSmaRules.filter { it.enabled }
                        val activePriceMaRules = cfg.priceVsMaRules.filter { it.enabled }
                        val activeMaCrossRules = cfg.maCrossRules.filter { it.enabled && it.isDynamicFormula() }
                        (cfg.priceIndicatorsEnabled && activePriceIndRules.any {
                            (it.left.timeframe.isIntraday && it.left.timeframe != PriceIndicatorTimeframe.M1) ||
                                (it.right.timeframe.isIntraday && it.right.timeframe != PriceIndicatorTimeframe.M1)
                        }) ||
                        (cfg.volumeEnabled && activeVolumeRules.any { it.timeframe.isIntraday }) ||
                        (cfg.volumeSmaEnabled && activeVolumeSmaRules.any { it.timeframe.isIntraday }) ||
                        (cfg.priceVsMaEnabled && activePriceMaRules.any { it.timeframe.isIntraday }) ||
                        (cfg.maCrossEnabled && activeMaCrossRules.any { it.timeframe.isIntraday })
                    }
                    val needsDailyOrHigher = if (cfg.hasFilterGroups()) {
                        groupActiveInstances.any { inst ->
                            val sec = inst.toSectionConfig()
                            when (inst.type) {
                                ScreenerConditionType.PRICE_INDICATORS -> sec.priceIndicatorRules.any {
                                    it.enabled && (!it.left.timeframe.isIntraday || !it.right.timeframe.isIntraday)
                                }
                                ScreenerConditionType.VOLUME -> sec.volumeRules.any { it.enabled && !it.timeframe.isIntraday }
                                ScreenerConditionType.VOLUME_SMA -> sec.volumeSmaRules.any { it.enabled && !it.timeframe.isIntraday }
                                ScreenerConditionType.PRICE_VS_MA -> sec.priceVsMaRules.any { it.enabled && !it.timeframe.isIntraday }
                                ScreenerConditionType.MA_CROSS -> sec.maCrossRules.any {
                                    it.enabled && it.isDynamicFormula() && !it.timeframe.isIntraday
                                }
                                else -> false
                            }
                        }
                    } else {
                        val activePriceIndRules = cfg.priceIndicatorRules.filter { it.enabled }
                        val activeVolumeRules = cfg.volumeRules.filter { it.enabled }
                        val activeVolumeSmaRules = cfg.volumeSmaRules.filter { it.enabled }
                        val activePriceMaRules = cfg.priceVsMaRules.filter { it.enabled }
                        val activeMaCrossRules = cfg.maCrossRules.filter { it.enabled && it.isDynamicFormula() }
                        (cfg.priceIndicatorsEnabled && activePriceIndRules.any {
                            !it.left.timeframe.isIntraday || !it.right.timeframe.isIntraday
                        }) ||
                        (cfg.volumeEnabled && activeVolumeRules.any { !it.timeframe.isIntraday }) ||
                        (cfg.volumeSmaEnabled && activeVolumeSmaRules.any { !it.timeframe.isIntraday }) ||
                        (cfg.priceVsMaEnabled && activePriceMaRules.any { !it.timeframe.isIntraday }) ||
                        (cfg.maCrossEnabled && activeMaCrossRules.any { !it.timeframe.isIntraday })
                    }
                    val needs1m = if (cfg.hasFilterGroups()) {
                        groupActiveInstances.any { inst ->
                            val sec = inst.toSectionConfig()
                            when (inst.type) {
                                ScreenerConditionType.TECHNICAL_SCORE -> sec.technicalScoreRules.any {
                                    it.enabled && it.timeframe == ChartTimeframe.M1
                                }
                                ScreenerConditionType.PRICE_INDICATORS -> sec.priceIndicatorRules.any {
                                    it.enabled && (
                                        it.left.timeframe == PriceIndicatorTimeframe.M1 ||
                                        it.right.timeframe == PriceIndicatorTimeframe.M1
                                    )
                                }
                                else -> false
                            }
                        }
                    } else {
                        (cfg.technicalScoreEnabled &&
                            cfg.technicalScoreRules.any { it.enabled && it.timeframe == ChartTimeframe.M1 }) ||
                        (cfg.priceIndicatorsEnabled &&
                            cfg.priceIndicatorRules.any {
                                it.enabled && (
                                    it.left.timeframe == PriceIndicatorTimeframe.M1 ||
                                    it.right.timeframe == PriceIndicatorTimeframe.M1
                                )
                            })
                    }
                    val anyOhlcRuleEnabled = needsIntraday || needsDailyOrHigher || needs1m
                    PriceHydrationSpec(
                        enabled = anyOhlcRuleEnabled,
                        needsIntraday = needsIntraday,
                        needsDailyOrHigher = needsDailyOrHigher,
                        needs1m = needs1m,
                        criteriaWithoutQuery = f.copy(query = "")
                    )
                }
                .distinctUntilChanged()
                .flatMapLatest { spec ->
                    if (!spec.enabled || (!spec.needsIntraday && !spec.needsDailyOrHigher && !spec.needs1m)) {
                        activeHydrationJob?.cancel()
                        activeHydrationJob = null
                        activeHydrationKey = null
                        flowOf(null)
                    } else {
                        combine(
                            marketRepository.observeStocks(),
                            qualityActiveStocksFlow,
                            activeSavedIdFlow
                        ) { stocks, qualityActiveMap, activeSavedId ->
                            if (stocks.isEmpty()) return@combine spec to emptyList<String>()
                            val criteria = spec.criteriaWithoutQuery
                            val activeSaved = activeSavedId?.let { id ->
                                latestSavedScreeners.firstOrNull { it.id == id }
                            }
                            val activeBuiltIn = if (activeSavedId == null) {
                                latestBuiltInConfigs[criteria.screenerTab]
                            } else {
                                null
                            }
                            val isMasterActive = com.example.domain.indicator.isMasterQualityScreener(activeSaved)
                            val effectiveBasePool = when {
                                isMasterActive -> com.example.domain.model.ScreenerBasePool.FULL_UNIVERSE
                                activeSaved != null -> com.example.domain.model.ScreenerBasePool.normalize(activeSaved.basePoolMode)
                                activeBuiltIn != null -> com.example.domain.model.ScreenerBasePool.normalize(activeBuiltIn.basePoolMode)
                                else -> com.example.domain.model.ScreenerBasePool.normalize(criteria.basePoolMode)
                            }
                            val useMasterPool = !isMasterActive &&
                                effectiveBasePool == com.example.domain.model.ScreenerBasePool.MASTER_QUALITY &&
                                qualityActiveMap.isNotEmpty()

                            val poolStocks = if (useMasterPool) {
                                val normalizedPoolKeys = qualityActiveMap.keys
                                stocks.filter { stock ->
                                    val sym = stock.metadata.symbol.uppercase(Locale.US)
                                    val baseSym = sym.substringBefore('.')
                                    normalizedPoolKeys.contains(sym) || normalizedPoolKeys.contains(baseSym)
                                }
                            } else {
                                val preferVolumeOrder = criteria.conditionConfig.isCustomized &&
                                    (criteria.conditionConfig.hasEnabledConditionType(ScreenerConditionType.VOLUME) ||
                                        criteria.conditionConfig.hasEnabledConditionType(ScreenerConditionType.VOLUME_SMA))
                                val fastMatched = stocks.asSequence()
                                    .filter { ScreenerEvaluator.matchesFastPreFilter(it, criteria) }
                                    .toList()
                                    .let { list ->
                                        if (preferVolumeOrder) {
                                            list.sortedByDescending { it.volumeVsWeekAvgPercent }
                                        } else {
                                            list
                                        }
                                    }
                                fastMatched.ifEmpty {
                                    stocks.take(100)
                                }.take(200)
                            }

                            // Hydrate ALL ACTIVE stocks in the active Base Pool (even when Data Saver is ON)
                            // so candle-based Price Indicators never silently return 0 matches.
                            val unhydratedSymbols = poolStocks.asSequence()
                                .filter { stock ->
                                    val missingIntraday = spec.needsIntraday &&
                                        (stock.candlesByPriceTimeframe[com.example.domain.model.PriceIndicatorTimeframe.M5]?.size ?: 0) < 15
                                    val missingDaily = spec.needsDailyOrHigher &&
                                        (stock.candlesByPriceTimeframe[com.example.domain.model.PriceIndicatorTimeframe.D1]?.size ?: 0) < 200
                                    missingIntraday || missingDaily
                                }
                                .map { it.metadata.symbol }
                                .distinct()
                                .toList()
                            spec to unhydratedSymbols
                        }
                            .distinctUntilChanged()
                            .flowOn(Dispatchers.Default)
                    }
                }
                .catch { e ->
                    Log.w("ScreenerViewModel", "OHLC hydration pipeline error: ${e.message}")
                }
                .collect { payload ->
                    val (spec, candidates) = payload ?: return@collect
                    val specChanged = activeHydrationKey != spec
                    if (specChanged) {
                        activeHydrationJob?.cancel()
                        activeHydrationKey = spec
                    }
                    if (candidates.isEmpty() || syncMetaFlow.value.isOffline) return@collect
                    if (!com.example.GrowApplication.isActivePollingAllowed()) return@collect
                    if (!specChanged && activeHydrationJob?.isActive == true) {
                        return@collect
                    }
                    activeHydrationJob = viewModelScope.launch {
                        // Brief debounce after filter/tab changes; proceeds even in Data Saver for Price Indicators
                        delay(800L)
                        if (!com.example.GrowApplication.isActivePollingAllowed()) {
                            return@launch
                        }
                        try {
                            if (spec.needsIntraday || spec.needsDailyOrHigher) {
                                marketRepository.hydratePriceIndicatorCandles(
                                    symbols = candidates,
                                    needsIntraday = spec.needsIntraday,
                                    needsDailyOrHigher = spec.needsDailyOrHigher
                                )
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (t: Throwable) {
                            Log.w("ScreenerViewModel", "OHLC hydration failed safely: ${t.message}")
                        }
                    }
                }
        }

        // Throttled background Shareholding PDF QoQ (F% & SS) backfill from NSE/SEBI with Screener.in fallback:
        // Prioritizes stocks missing all of promoterQoq/fiiQoq/diiQoq/fPctQoq (highest market cap first, or
        // active F% filter matches first), respecting the 7-day Room TTL and batch limits.
        if (enrichmentRepository != null) {
            viewModelScope.launch {
                var activePdfFilterKey: String? = null
                combine(
                    filterFlow,
                    marketRepository.observeStocks(),
                    qualityActiveStocksFlow
                ) { criteria, stocks, qActiveMap ->
                    val cfg = criteria.conditionConfig
                    val pdfFilterActive = cfg.isCustomized &&
                        cfg.hasEnabledConditionType(ScreenerConditionType.SHAREHOLDING_QOQ)
                    val filterKey = "${criteria.screenerTab.name}|${pdfFilterActive}|${cfg.shareholdingPdfOperator}|${cfg.shareholdingPdfThresholdPct}|${cfg.shareholdingQoqMatchMode}|${cfg.shareholdingQoqMinMatchCount}|${cfg.shareholdingQoqRules}|${cfg.filterGroups.hashCode()}|${criteria.sortOption.name}|${criteria.query.trim().lowercase()}"
                    if (stocks.isEmpty()) {
                        return@combine filterKey to emptyList<String>()
                    }
                    val now = System.currentTimeMillis()
                    val shareholdingTtl = com.example.data.remote.DataFreshnessPolicy.ttlMillisFor(
                        com.example.data.remote.DataTier.TIER_5_SHAREHOLDING,
                        now
                    )
                    val pdfMap = enrichmentRepository.shareholdingPdfBySymbol.value
                    val qByNormalizedKey = if (qActiveMap.isEmpty()) {
                        emptyMap()
                    } else {
                        qActiveMap.entries.associateBy(
                            keySelector = { StockEnrichmentRepository.tickerKey(it.key) },
                            valueTransform = { it.value }
                        )
                    }
                    val targetLimit = 10
                    val candidates = ArrayList<String>(targetLimit)
                    val seen = HashSet<String>(targetLimit * 2)

                    val orderedStocks = if (pdfFilterActive) {
                        stocks.filter { ScreenerEvaluator.matchesFastPreFilter(it, criteria) }
                    } else {
                        stocks.sortedByDescending { it.metadata.marketCapCr }
                    }

                    for (stock in orderedStocks) {
                        if (candidates.size >= targetLimit) break
                        val key = StockEnrichmentRepository.tickerKey(stock.metadata.symbol)
                        if (key.isEmpty() || !seen.add(key)) continue
                        val cachedPdf = pdfMap[key]
                        val qRow = qByNormalizedKey[key]
                        val hasAnySplitOrFPct = cachedPdf != null && (
                            cachedPdf.promoterQoqPct != null ||
                                cachedPdf.fiiQoqPct != null ||
                                cachedPdf.diiQoqPct != null ||
                                kotlin.math.abs(cachedPdf.qoqChangePct) > 1e-9
                            ) || (
                            qRow != null && (
                                qRow.promoterQoqPct != null ||
                                    qRow.fiiQoqPct != null ||
                                    qRow.diiQoqPct != null ||
                                    qRow.pdfQoqPct != null
                                )
                            )
                        val backfilledRecently = qRow != null &&
                            qRow.shareholdingBackfilledAtMillis > 0L &&
                            (now - qRow.shareholdingBackfilledAtMillis) < shareholdingTtl
                        val pdfFresh = cachedPdf != null &&
                            (now - cachedPdf.fetchedAtMillis) < shareholdingTtl
                        if ((hasAnySplitOrFPct && (pdfFresh || backfilledRecently)) ||
                            (!hasAnySplitOrFPct && backfilledRecently)
                        ) {
                            continue
                        }
                        candidates.add(stock.metadata.symbol)
                    }
                    filterKey to candidates
                }
                    .flowOn(Dispatchers.Default)
                    .distinctUntilChanged()
                    .catch { e ->
                        if (e is CancellationException) throw e
                        Log.w("ScreenerViewModel", "Shareholding PDF hydration pipeline error: ${e.message}")
                    }
                    .collect { (filterKey, candidates) ->
                        val filterChanged = activePdfFilterKey != filterKey
                        if (filterChanged) {
                            activePdfHydrationJob?.cancel()
                            activePdfFilterKey = filterKey
                        }
                        if (candidates.isEmpty() || !com.example.GrowApplication.isActivePollingAllowed()) return@collect
                        if (!filterChanged && activePdfHydrationJob?.isActive == true) return@collect
                        activePdfHydrationJob = viewModelScope.launch(Dispatchers.IO) {
                            delay(1_500L)
                            try {
                                enrichmentRepository.hydrateShareholdingPdfBatch(
                                    symbols = candidates,
                                    maxConcurrency = 3,
                                    maxBatchSize = 10
                                )
                            } catch (e: CancellationException) {
                                throw e
                            } catch (t: Throwable) {
                                Log.w("ScreenerViewModel", "Shareholding PDF batch failed safely: ${t.message}")
                            }
                        }
                    }
            }
        }

        // Persist last synced Watchlist & Screener results into Room for reliable offline access
        viewModelScope.launch {
            uiState
                .map { state ->
                    Triple(
                        state.allStocks,
                        state.watchlistSymbols,
                        QuadCachePayload(
                            filtered = state.filteredStocks,
                            key = state.activeSavedScreenerId ?: "tab_${state.filters.screenerTab.name}",
                            title = state.activeScreenerName,
                            timeframe = state.filters.timeframe,
                            summary = state.filters.matchSummaryBadge
                        )
                    )
                }
                .distinctUntilChanged { a, b ->
                    a.second == b.second &&
                        a.third.key == b.third.key &&
                        a.third.timeframe == b.third.timeframe &&
                        a.third.summary == b.third.summary &&
                        a.third.filtered.size == b.third.filtered.size &&
                        a.first.size == b.first.size
                }
                .collectLatest { (allStocks, watchlistSymbols, screenerPayload) ->
                    if (allStocks.isEmpty()) return@collectLatest
                    delay(400L)
                    runCatching {
                        marketRepository.cacheWatchlistStocks(allStocks, watchlistSymbols)
                        marketRepository.cacheScreenerResult(
                            screenerKey = screenerPayload.key,
                            screenerTitle = screenerPayload.title,
                            timeframe = screenerPayload.timeframe,
                            matchedStocks = screenerPayload.filtered,
                            totalUniverseCount = allStocks.size,
                            filterSummary = screenerPayload.summary
                        )
                    }.onFailure { err ->
                        if (err is CancellationException) throw err
                    }
                }
        }

        // Persist last viewed market snapshot (indices + viewed stocks + active view) into DataStore
        // so the dashboard renders immediately on next launch even with a slow or offline connection.
        if (marketDataCacheStore != null) {
            viewModelScope.launch {
                uiState
                    .map { state ->
                        DataStoreSnapshotPayload(
                            indices = state.indices,
                            viewedStocks = state.filteredStocks.ifEmpty { state.allStocks },
                            watchlistStocks = state.watchlistStocks,
                            activeTab = state.filters.screenerTab,
                            activeSavedScreenerId = state.activeSavedScreenerId,
                            activeTimeframe = state.filters.timeframe,
                            lastSyncedMillis = state.lastSyncedMillis,
                            hasFreshData = state.allStocks.any { !it.isFromCache }
                        )
                    }
                    .distinctUntilChanged { a, b ->
                        a.hasFreshData == b.hasFreshData &&
                            a.activeTab == b.activeTab &&
                            a.activeSavedScreenerId == b.activeSavedScreenerId &&
                            a.activeTimeframe == b.activeTimeframe &&
                            a.lastSyncedMillis == b.lastSyncedMillis &&
                            a.indices == b.indices &&
                            a.viewedStocks.firstOrNull()?.metadata?.symbol == b.viewedStocks.firstOrNull()?.metadata?.symbol &&
                            a.viewedStocks.size == b.viewedStocks.size &&
                            a.watchlistStocks.size == b.watchlistStocks.size
                    }
                    .collectLatest { payload ->
                        if (!payload.hasFreshData && payload.indices.isEmpty()) return@collectLatest
                        if (payload.viewedStocks.isEmpty() && payload.indices.isEmpty()) return@collectLatest
                        delay(750L)
                        runCatching {
                            marketDataCacheStore.saveLastViewedMarketData(
                                indices = payload.indices,
                                viewedStocks = payload.viewedStocks,
                                watchlistStocks = payload.watchlistStocks,
                                activeTab = payload.activeTab,
                                activeSavedScreenerId = payload.activeSavedScreenerId,
                                activeTimeframe = payload.activeTimeframe,
                                cachedAtMillis = payload.lastSyncedMillis.takeIf { it > 0L }
                                    ?: System.currentTimeMillis()
                            )
                        }.onFailure { err ->
                            if (err is CancellationException) throw err
                        }
                    }
            }
        }
    }

    private suspend fun refreshIndicesSafely() {
        if (!indexSyncInFlight.compareAndSet(false, true)) return
        try {
            runCatching { marketRepository.refreshIndicesNow() }
        } finally {
            indexSyncInFlight.set(false)
        }
    }

    private data class DataStoreSnapshotPayload(
        val indices: List<MarketIndex>,
        val viewedStocks: List<IntradayStock>,
        val watchlistStocks: List<IntradayStock>,
        val activeTab: GrowwScreenerTab,
        val activeSavedScreenerId: String?,
        val activeTimeframe: ChartTimeframe,
        val lastSyncedMillis: Long,
        val hasFreshData: Boolean
    )

    private data class QuadCachePayload(
        val filtered: List<IntradayStock>,
        val key: String,
        val title: String,
        val timeframe: ChartTimeframe,
        val summary: String
    )

    private data class PriceHydrationSpec(
        val enabled: Boolean,
        val needsIntraday: Boolean,
        val needsDailyOrHigher: Boolean,
        val needs1m: Boolean = false,
        val criteriaWithoutQuery: ScreenerCriteria
    )

    fun retryCloudSync() {
        val syncRepo = cloudSyncRepository ?: return
        val uid = currentUserId ?: return
        syncRepo.clearBackoff()
        syncMetaFlow.update { it.copy(cloudSyncError = null) }
        startRealtimeCloudSync(syncRepo, uid, forceRefreshToken = true)
    }

    private fun mergeScreenerLww(local: SavedScreener?, remote: SavedScreener?): SavedScreener? {
        return when {
            local == null -> remote
            remote == null -> local
            remote.updatedAtMillis > local.updatedAtMillis -> remote
            local.updatedAtMillis > remote.updatedAtMillis -> local
            else -> remote
        }
    }

    /**
     * Force Pull (Cloud -> Local): fetches every active screener directly from
     * `users/{uid}/screeners` with `Source.SERVER` (bypassing stale local cache
     * and overly strict updatedAt/tombstone checks) and upserts cleanly locally.
     */
    fun forcePullFromCloud() {
        val syncRepo = cloudSyncRepository ?: return
        val uid = currentUserId ?: return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                syncMetaFlow.update { it.copy(cloudSyncError = null, actionFeedback = "Force pulling screeners from cloud…") }
                val pulled = syncRepo.forcePullFromServer(uid)
                val cloudSaved = com.example.domain.indicator.pinAndNormalizeMasterScreener(
                    pulled.savedScreeners.filterNot { it.isDeleted }.distinctBy { it.id }
                )
                val cloudBuiltIns = pulled.builtInConfigs.filterValues { !it.isDeleted }
                latestSavedScreeners = cloudSaved
                latestBuiltInConfigs = cloudBuiltIns
                latestDeletedBuiltInTabs = pulled.deletedBuiltInTabs
                latestScreenerTombstones = pulled.deletedScreenerTimestamps
                pendingSavedUpserts.clear()
                pendingBuiltInUpserts.clear()
                synchronized(pendingSavedDeletes) { pendingSavedDeletes.clear() }
                pendingSavedDeleteTimestamps.clear()
                runCatching {
                    prefsRepository.replaceScreenersAndDeletedTabsFromCloud(
                        saved = cloudSaved,
                        builtIns = cloudBuiltIns,
                        deletedBuiltIns = pulled.deletedBuiltInTabs,
                        tombstones = pulled.deletedScreenerTimestamps
                    )
                }.onFailure { err ->
                    if (err is CancellationException) throw err
                    com.example.data.repository.SyncDiagnosticsStore.logPullFail("local_datastore_force_pull", err)
                }
                val maxRemoteTs = maxOf(
                    cloudSaved.maxOfOrNull { it.updatedAtMillis } ?: 0L,
                    cloudBuiltIns.values.maxOfOrNull { it.updatedAtMillis } ?: 0L
                )
                com.example.data.repository.SyncDiagnosticsStore.logPullOk(
                    path = "users/$uid/screeners(force_pull)",
                    docCount = cloudSaved.size + cloudBuiltIns.size,
                    remoteUpdatedAt = maxRemoteTs,
                    localUpdatedAt = maxRemoteTs,
                    action = "FORCE_PULL",
                    screenerCount = cloudSaved.size
                )
                com.example.data.repository.SyncDiagnosticsStore.updateCounts(
                    screenerCount = cloudSaved.size,
                    localScreenerCount = cloudSaved.size,
                    cloudScreenerCount = cloudSaved.size
                )
                syncMetaFlow.update {
                    it.copy(
                        isCloudSynced = true,
                        cloudSyncError = null,
                        actionFeedback = "Force Pull complete: ${cloudSaved.size} screeners loaded from cloud"
                    )
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                val msg = CloudSyncRepository.formatCloudSyncError("users/$uid/screeners", e)
                com.example.data.repository.SyncDiagnosticsStore.logPullFail("users/$uid/screeners(force_pull)", e)
                syncMetaFlow.update { it.copy(cloudSyncError = msg, actionFeedback = "Force Pull failed: $msg") }
            }
        }
    }

    /**
     * Force Push (Local -> Cloud): uploads the complete serialized JSON condition tree
     * (`rootNodeJson`, `conditionGroupsJson`, `conditionConfig`) of every active local
     * screener directly to `users/{uid}/screeners/{screenerId}` and refreshes counts.
     */
    fun forcePushToCloud() {
        val syncRepo = cloudSyncRepository ?: return
        val uid = currentUserId ?: return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                syncMetaFlow.update { it.copy(cloudSyncError = null, actionFeedback = "Force pushing local screeners to cloud…") }
                val localSaved = com.example.domain.indicator.pinAndNormalizeMasterScreener(
                    latestSavedScreeners.filterNot { it.isDeleted }.distinctBy { it.id }
                )
                val localBuiltIns = latestBuiltInConfigs.values.filterNot { it.isDeleted }
                val now = System.currentTimeMillis()
                var pushedCount = 0
                val pushErrors = mutableListOf<String>()
                localSaved.forEach { screener ->
                    val stamped = screener.sanitizedForUi().copy(
                        isDeleted = false,
                        updatedAtMillis = maxOf(screener.updatedAtMillis, now)
                    )
                    runCatching {
                        syncRepo.saveScreener(uid, stamped, isBuiltIn = false)
                        pendingSavedUpserts.remove(screener.id)
                        pushedCount++
                    }.onFailure { err ->
                        if (err is CancellationException) throw err
                        pushErrors.add(CloudSyncRepository.formatCloudSyncError("users/$uid/screeners/${screener.id}", err))
                    }
                }
                localBuiltIns.forEach { cfg ->
                    val stamped = cfg.sanitizedForUi().copy(
                        isDeleted = false,
                        updatedAtMillis = maxOf(cfg.updatedAtMillis, now)
                    )
                    runCatching {
                        syncRepo.saveScreener(uid, stamped, isBuiltIn = true)
                        pendingBuiltInUpserts.remove(cfg.screenerTab)
                    }.onFailure { err ->
                        if (err is CancellationException) throw err
                        pushErrors.add(CloudSyncRepository.formatCloudSyncError("users/$uid/screeners/${cfg.screenerTab}", err))
                    }
                }
                val serverCheck = runCatching { syncRepo.forcePullFromServer(uid) }.getOrNull()
                val cloudCount = serverCheck?.savedScreeners?.size ?: pushedCount
                com.example.data.repository.SyncDiagnosticsStore.updateCounts(
                    screenerCount = localSaved.size,
                    localScreenerCount = localSaved.size,
                    cloudScreenerCount = cloudCount
                )
                syncMetaFlow.update {
                    it.copy(
                        isCloudSynced = pushErrors.isEmpty(),
                        cloudSyncError = pushErrors.firstOrNull(),
                        actionFeedback = if (pushErrors.isEmpty()) {
                            "Force Push complete: $pushedCount local screeners synced (Cloud: $cloudCount)"
                        } else {
                            "Force Push partial: $pushedCount sent, ${pushErrors.size} failed"
                        }
                    )
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                val msg = CloudSyncRepository.formatCloudSyncError("users/$uid/screeners", e)
                syncMetaFlow.update { it.copy(cloudSyncError = msg, actionFeedback = "Force Push failed: $msg") }
            }
        }
    }

    fun forceSyncNow() {
        val syncRepo = cloudSyncRepository ?: return
        val uid = currentUserId ?: return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                syncMetaFlow.update { it.copy(cloudSyncError = null, actionFeedback = "Syncing with cloud…") }
                val pulled = syncRepo.forcePullFromServer(uid)

                val pendingBuiltInDeletesSnap = synchronized(pendingBuiltInDeletes) { pendingBuiltInDeletes.toSet() }
                val pendingBuiltInRestoresSnap = synchronized(pendingBuiltInRestores) { pendingBuiltInRestores.toSet() }
                val pendingSavedDeletesSnap = synchronized(pendingSavedDeletes) { pendingSavedDeletes.toSet() }
                val pendingAddsSnap = synchronized(pendingWatchlistAdds) { pendingWatchlistAdds.toSet() }
                val pendingRemovesSnap = synchronized(pendingWatchlistRemoves) { pendingWatchlistRemoves.toSet() }

                val reconciledDeletedBuiltIns = (pulled.deletedBuiltInTabs + pendingBuiltInDeletesSnap) - pendingBuiltInRestoresSnap
                synchronized(pendingBuiltInDeletes) { pendingBuiltInDeletes.removeAll(pulled.deletedBuiltInTabs) }
                synchronized(pendingBuiltInRestores) { pendingBuiltInRestores.removeAll { it !in pulled.deletedBuiltInTabs } }

                val mergedTombstones = LinkedHashMap<String, Long>()
                latestScreenerTombstones.forEach { (id, ts) ->
                    if (ts > 0L) mergedTombstones[id] = maxOf(mergedTombstones[id] ?: 0L, ts)
                }
                pendingSavedDeleteTimestamps.forEach { (id, ts) ->
                    if (ts > 0L) mergedTombstones[id] = maxOf(mergedTombstones[id] ?: 0L, ts)
                }
                pulled.deletedScreenerTimestamps.forEach { (id, ts) ->
                    if (ts > 0L) mergedTombstones[id] = maxOf(mergedTombstones[id] ?: 0L, ts)
                }
                pendingSavedDeleteTimestamps.entries.removeIf { (id, pendingTs) ->
                    val remoteTs = maxOf(
                        pulled.deletedScreenerTimestamps[id] ?: 0L,
                        pulled.deletedScreenerTimestamps[CloudSyncRepository.sanitizeDocId(id)] ?: 0L
                    )
                    remoteTs >= pendingTs
                }

                fun tombstoneFor(id: String): Long = maxOf(
                    mergedTombstones[id] ?: 0L,
                    mergedTombstones[CloudSyncRepository.sanitizeDocId(id)] ?: 0L
                )

                fun isBlockedByTombstone(screener: SavedScreener): Boolean {
                    if (com.example.domain.indicator.isMasterQualityScreener(screener)) return false
                    if (screener.isDeleted) return true
                    val tombTs = tombstoneFor(screener.id)
                    if (tombTs > 0L && screener.updatedAtMillis <= tombTs) return true
                    if (tombTs == 0L && screener.id in pendingSavedDeletesSnap) {
                        return true
                    }
                    return false
                }

                val remoteSavedById = pulled.savedScreeners
                    .filterNot(::isBlockedByTombstone)
                    .associateBy { it.id }
                val localSavedById = latestSavedScreeners
                    .filterNot(::isBlockedByTombstone)
                    .associateBy { it.id }
                    .toMutableMap()
                pendingSavedUpserts.forEach { (id, localScreener) ->
                    val tombTs = tombstoneFor(id)
                    val remoteTs = remoteSavedById[id]?.updatedAtMillis ?: 0L
                    val canKeepUpsert = !isBlockedByTombstone(localScreener) &&
                        (tombTs == 0L || localScreener.updatedAtMillis > tombTs)
                    if (canKeepUpsert) {
                        if (remoteTs >= localScreener.updatedAtMillis && remoteSavedById.containsKey(id)) {
                            pendingSavedUpserts.remove(id, localScreener)
                        } else {
                            val existing = localSavedById[id]
                            if (existing == null || localScreener.updatedAtMillis >= existing.updatedAtMillis) {
                                localSavedById[id] = localScreener
                            }
                        }
                    } else if (tombTs > 0L && tombTs >= localScreener.updatedAtMillis) {
                        pendingSavedUpserts.remove(id, localScreener)
                    }
                }

                val mergedSavedMap = LinkedHashMap<String, SavedScreener>()
                val savedToPush = mutableListOf<SavedScreener>()
                val allSavedIds = LinkedHashSet<String>().apply {
                    addAll(remoteSavedById.keys)
                    addAll(localSavedById.keys)
                }
                for (id in allSavedIds) {
                    val remote = remoteSavedById[id]
                    val local = localSavedById[id]
                    val winner = mergeScreenerLww(local, remote)?.sanitizedForUi() ?: continue
                    if (isBlockedByTombstone(winner)) continue
                    mergedSavedMap[id] = winner
                    if (local != null && !isBlockedByTombstone(local) &&
                        (remote == null || local.updatedAtMillis > remote.updatedAtMillis)
                    ) {
                        savedToPush.add(local.sanitizedForUi())
                    }
                }
                val cleanedSaved = com.example.domain.indicator.pinAndNormalizeMasterScreener(
                    mergedSavedMap.values.filterNot(::isBlockedByTombstone)
                )

                val localBuiltInsSnap = LinkedHashMap<GrowwScreenerTab, SavedScreener>()
                latestBuiltInConfigs.forEach { (tab, cfg) ->
                    if (tab !in pendingBuiltInResets && tab !in reconciledDeletedBuiltIns) {
                        localBuiltInsSnap[tab] = cfg
                    }
                }
                pendingBuiltInUpserts.forEach { (tab, localCfg) ->
                    if (tab !in pendingBuiltInResets && tab !in reconciledDeletedBuiltIns) {
                        val existing = localBuiltInsSnap[tab]
                        if (existing == null || localCfg.updatedAtMillis >= existing.updatedAtMillis) {
                            localBuiltInsSnap[tab] = localCfg
                        }
                    }
                }

                val mergedBuiltIns = LinkedHashMap<GrowwScreenerTab, SavedScreener>()
                val builtInsToPush = mutableListOf<SavedScreener>()
                val allTabs = LinkedHashSet<GrowwScreenerTab>().apply {
                    addAll(pulled.builtInConfigs.keys)
                    addAll(localBuiltInsSnap.keys)
                }
                for (tab in allTabs) {
                    if (tab in pendingBuiltInResets || tab in reconciledDeletedBuiltIns) continue
                    val remote = pulled.builtInConfigs[tab]
                    val local = localBuiltInsSnap[tab]
                    val winner = mergeScreenerLww(local, remote)?.sanitizedForUi() ?: continue
                    mergedBuiltIns[tab] = winner
                    if (local != null && (remote == null || local.updatedAtMillis > remote.updatedAtMillis)) {
                        builtInsToPush.add(local.sanitizedForUi())
                    }
                }

                // Push any newer or missing local screeners to Firestore so both devices converge immediately
                val pushErrors = mutableListOf<String>()
                savedToPush.forEach { screener ->
                    runCatching {
                        syncRepo.saveScreener(uid, screener, isBuiltIn = false)
                        pendingSavedUpserts.remove(screener.id, screener)
                    }.onFailure { err ->
                        val msg = CloudSyncRepository.formatCloudSyncError("users/$uid/screeners/${screener.id}", err)
                        pushErrors.add(msg)
                        Log.w("ScreenerViewModel", "Force sync push failed for ${screener.id}: $msg")
                    }
                }
                builtInsToPush.forEach { cfg ->
                    runCatching {
                        syncRepo.saveScreener(uid, cfg, isBuiltIn = true)
                        pendingBuiltInUpserts.remove(cfg.screenerTab, cfg)
                    }.onFailure { err ->
                        val msg = CloudSyncRepository.formatCloudSyncError("users/$uid/screeners/${cfg.screenerTab}", err)
                        pushErrors.add(msg)
                        Log.w("ScreenerViewModel", "Force sync push failed for ${cfg.screenerTab}: $msg")
                    }
                }

                val prevSavedSnapshot = latestSavedScreeners
                val prevBuiltInsSnapshot = latestBuiltInConfigs
                val didLocalChange = cleanedSaved != prevSavedSnapshot || mergedBuiltIns != prevBuiltInsSnapshot
                latestSavedScreeners = cleanedSaved
                latestBuiltInConfigs = mergedBuiltIns
                latestDeletedBuiltInTabs = reconciledDeletedBuiltIns
                latestScreenerTombstones = mergedTombstones
                runCatching {
                    prefsRepository.replaceScreenersAndDeletedTabsFromCloud(
                        saved = cleanedSaved,
                        builtIns = mergedBuiltIns,
                        deletedBuiltIns = reconciledDeletedBuiltIns,
                        tombstones = mergedTombstones
                    )
                }.onFailure { err ->
                    if (err is CancellationException) throw err
                    com.example.data.repository.SyncDiagnosticsStore.logPullFail("local_datastore_screeners", err)
                }
                reconcileCloudAlertIds(cleanedSaved, mergedBuiltIns)
                val maxRemoteTs = maxOf(
                    pulled.savedScreeners.maxOfOrNull { it.updatedAtMillis } ?: 0L,
                    pulled.builtInConfigs.values.maxOfOrNull { it.updatedAtMillis } ?: 0L
                )
                val maxLocalTs = maxOf(
                    prevSavedSnapshot.maxOfOrNull { it.updatedAtMillis } ?: 0L,
                    prevBuiltInsSnapshot.values.maxOfOrNull { it.updatedAtMillis } ?: 0L
                )
                com.example.data.repository.SyncDiagnosticsStore.logPullOk(
                    path = "users/$uid/screeners+tabs(force)",
                    docCount = pulled.savedScreeners.size + pulled.builtInConfigs.size,
                    remoteUpdatedAt = maxRemoteTs,
                    localUpdatedAt = maxLocalTs,
                    action = if (didLocalChange) "UPDATED" else "SKIPPED",
                    screenerCount = cleanedSaved.size
                )
                com.example.data.repository.SyncDiagnosticsStore.updateCounts(
                    screenerCount = cleanedSaved.size,
                    localScreenerCount = cleanedSaved.size,
                    cloudScreenerCount = pulled.savedScreeners.size
                )

                // Reconcile Master Quality ACTIVE stock list (LWW)
                var qualityActiveCount = qualitySummaryFlow.value.activeCount
                masterQualityRepository?.let { qRepo ->
                    val (localDate, localTs) = qRepo.getLastScanMeta()
                    val localActiveSymbols = qRepo.getActiveSymbolsSet().sorted()
                    val remotePool = pulled.masterQualityPool
                    val remoteTs = remotePool?.updatedAtMillis ?: 0L
                    val remoteSymbols = remotePool?.activeSymbols.orEmpty()
                    hasReceivedInitialCloudMqSnapshot = true
                    if (remoteSymbols.isNotEmpty() && (remoteTs > localTs || localActiveSymbols.isEmpty())) {
                        val universeStocks = latestStocksForQuality.ifEmpty {
                            runCatching { marketRepository.observeStocks().first() }.getOrDefault(emptyList())
                        }
                        val applied = runCatching {
                            qRepo.applyRemoteActiveSymbols(
                                scanDate = remotePool?.scanDate.orEmpty(),
                                activeSymbols = remoteSymbols,
                                remoteUpdatedAtMillis = remoteTs,
                                universeStocks = universeStocks,
                                forceApplyIfDifferent = true
                            )
                        }.onFailure { err ->
                            if (err is CancellationException) throw err
                            com.example.data.repository.SyncDiagnosticsStore.logPullFail("users/$uid/master_quality/latest(apply)", err)
                        }.getOrNull()
                        if (applied != null) {
                            qualitySummaryFlow.value = applied
                            qualityActiveCount = applied.activeCount
                            com.example.data.repository.SyncDiagnosticsStore.logPullOk(
                                path = "users/$uid/master_quality/latest(force)",
                                docCount = remoteSymbols.size,
                                remoteUpdatedAt = remoteTs,
                                localUpdatedAt = localTs,
                                action = "UPDATED",
                                mqActiveCount = applied.activeCount
                            )
                        } else {
                            qualityActiveCount = remoteSymbols.size
                            com.example.data.repository.SyncDiagnosticsStore.logPullOk(
                                path = "users/$uid/master_quality/latest(force)",
                                docCount = remoteSymbols.size,
                                remoteUpdatedAt = remoteTs,
                                localUpdatedAt = localTs,
                                action = "SKIPPED",
                                mqActiveCount = localActiveSymbols.size
                            )
                        }
                    } else if (localActiveSymbols.size > 1 && (remotePool == null || remoteSymbols.isEmpty() || localTs > remoteTs)) {
                        runCatching {
                            syncRepo.syncMasterQualityPool(
                                userId = uid,
                                scanDateIst = localDate,
                                activeSymbols = localActiveSymbols,
                                updatedAtMillis = localTs.takeIf { it > 0L } ?: System.currentTimeMillis()
                            )
                        }.onFailure { err ->
                            val msg = CloudSyncRepository.formatCloudSyncError("users/$uid/master_quality/latest", err)
                            pushErrors.add(msg)
                            Log.w("ScreenerViewModel", "Force sync Master Quality push failed: $msg")
                        }
                        qualityActiveCount = localActiveSymbols.size
                    } else if (localActiveSymbols.isNotEmpty()) {
                        qualityActiveCount = localActiveSymbols.size
                    }
                    com.example.data.repository.SyncDiagnosticsStore.updateCounts(
                        mqActiveCount = qualityActiveCount
                    )
                }
                if (pushErrors.isNotEmpty()) {
                    syncMetaFlow.update {
                        it.copy(cloudSyncError = pushErrors.first())
                    }
                }

                val reconciledWatchlist = (pulled.watchlistSymbols + pendingAddsSnap) - pendingRemovesSnap
                if (reconciledWatchlist.isNotEmpty() || pendingRemovesSnap.isNotEmpty() || latestWatchlistSymbols.isEmpty()) {
                    synchronized(pendingWatchlistAdds) { pendingWatchlistAdds.removeAll(pulled.watchlistSymbols) }
                    synchronized(pendingWatchlistRemoves) { pendingWatchlistRemoves.removeAll { it !in pulled.watchlistSymbols } }
                    if (reconciledWatchlist != latestWatchlistSymbols) {
                        latestWatchlistSymbols = reconciledWatchlist
                        runCatching { prefsRepository.replaceWatchlistFromCloud(reconciledWatchlist) }
                            .onFailure { if (it is CancellationException) throw it }
                    }
                }

                val activeId = activeSavedIdFlow.value
                val currentFilters = filterFlow.value
                val activeSyncedScreener: SavedScreener? = if (activeId != null) {
                    val activeCustom = cleanedSaved.firstOrNull { it.id == activeId }
                    if (activeCustom != null) {
                        val nextCriteria = activeCustom.toCriteria(query = currentFilters.query)
                        if (nextCriteria != currentFilters) {
                            filterFlow.value = nextCriteria
                            if (nextCriteria.timeframe != currentFilters.timeframe) {
                                quoteHub?.updateActiveTimeframe(nextCriteria.timeframe)
                            }
                        }
                        activeCustom.tsTimeframe?.let { raw ->
                            runCatching { ChartTimeframe.valueOf(raw) }.getOrNull()
                        }?.let { activeTableTsTimeframe = it }
                        activeCustom
                    } else {
                        val fallback = cleanedSaved.firstOrNull {
                            com.example.domain.indicator.isDynamicSetupsScreenerId(it.id) ||
                                it.name.equals("Dynamic Setups", ignoreCase = true)
                        } ?: cleanedSaved.firstOrNull {
                            com.example.domain.indicator.isMasterQualityScreener(it)
                        } ?: cleanedSaved.firstOrNull()
                        if (fallback != null) {
                            allScreenersSelectedFlow.value = false
                            activeSavedIdFlow.value = fallback.id
                            filterFlow.value = fallback.toCriteria(query = currentFilters.query)
                            quoteHub?.updateActiveTimeframe(fallback.timeframe)
                            fallback
                        } else {
                            activeSavedIdFlow.value = null
                            allScreenersSelectedFlow.value = true
                            null
                        }
                    }
                } else if (currentFilters.screenerTab in reconciledDeletedBuiltIns) {
                    val fallback = cleanedSaved.firstOrNull {
                        com.example.domain.indicator.isDynamicSetupsScreenerId(it.id) ||
                            it.name.equals("Dynamic Setups", ignoreCase = true)
                    } ?: cleanedSaved.firstOrNull {
                        com.example.domain.indicator.isMasterQualityScreener(it)
                    } ?: cleanedSaved.firstOrNull()
                    if (fallback != null) {
                        allScreenersSelectedFlow.value = false
                        activeSavedIdFlow.value = fallback.id
                        filterFlow.value = fallback.toCriteria(query = currentFilters.query)
                        quoteHub?.updateActiveTimeframe(fallback.timeframe)
                        fallback
                    } else {
                        activeSavedIdFlow.value = null
                        allScreenersSelectedFlow.value = true
                        null
                    }
                } else {
                    val cfg = mergedBuiltIns[currentFilters.screenerTab]
                    val nextCriteria = cfg?.toCriteria(query = currentFilters.query)
                        ?: defaultCriteriaForTab(currentFilters.screenerTab, query = currentFilters.query)
                    if (nextCriteria != currentFilters) {
                        filterFlow.value = nextCriteria
                        if (nextCriteria.timeframe != currentFilters.timeframe) {
                            quoteHub?.updateActiveTimeframe(nextCriteria.timeframe)
                        }
                    }
                    cfg?.tsTimeframe?.let { raw ->
                        runCatching { ChartTimeframe.valueOf(raw) }.getOrNull()
                    }?.let { activeTableTsTimeframe = it }
                    cfg
                }

                val activeName = activeSyncedScreener?.name?.trim()?.takeIf { it.isNotEmpty() }
                    ?: filterFlow.value.screenerTab.label
                val activeRuleCount = activeSyncedScreener?.effectiveActiveRuleCount
                    ?: filterFlow.value.conditionConfig.enabledSectionCount()
                val summary = "Synced: $activeName ($activeRuleCount rules) • $qualityActiveCount quality stocks"
                syncMetaFlow.update {
                    it.copy(
                        isCloudSynced = true,
                        cloudSyncError = null,
                        lastForceSyncSummary = summary,
                        actionFeedback = summary
                    )
                }
                _alertToastEvents.tryEmit(summary)
                if (com.example.GrowApplication.isAppInForegroundFlow.value) {
                    startRealtimeCloudSync(syncRepo, uid, forceRefreshToken = false)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val msg = CloudSyncRepository.formatCloudSyncError("users/$uid/screeners", e)
                syncMetaFlow.update {
                    it.copy(
                        isCloudSynced = false,
                        cloudSyncError = msg,
                        actionFeedback = "Sync failed: $msg"
                    )
                }
            }
        }
    }

    private fun startRealtimeCloudSync(
        syncRepo: CloudSyncRepository,
        userId: String,
        forceRefreshToken: Boolean = false
    ) {
        cloudSyncJob?.cancel()
        cloudSyncJob = viewModelScope.launch(Dispatchers.IO) {
            // Wait until FirebaseAuth.getInstance().currentUser matches userId and has a valid ID token
            // before issuing any Firestore reads, writes, or snapshot listeners.
            val authReady = syncRepo.awaitValidAuthUser(
                expectedUserId = userId,
                forceRefreshToken = forceRefreshToken
            )
            if (!authReady) {
                com.example.data.repository.SyncDiagnosticsStore.logWarn("Auth token not ready for users/$userId — realtime listeners not attached")
                syncMetaFlow.update {
                    it.copy(
                        isCloudSynced = false,
                        cloudSyncError = "Auth token not ready for users/$userId — tap Retry Sync"
                    )
                }
                return@launch
            }

            try {
                val localWatchlist = prefsRepository.watchlistSymbols.first()
                val localSaved = prefsRepository.savedScreeners.first()
                val localBuiltIns = prefsRepository.builtInScreenerConfigs.first()
                syncRepo.seedFromLocalIfNeeded(
                    userId = userId,
                    localWatchlist = localWatchlist,
                    localSaved = localSaved,
                    localBuiltIns = localBuiltIns,
                    localTombstones = latestScreenerTombstones
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                com.example.data.repository.SyncDiagnosticsStore.logPushFail(
                    uid = userId,
                    path = "users/$userId/meta/syncState",
                    screenerId = "seedFromLocalIfNeeded",
                    conditionCount = 0,
                    updatedAt = System.currentTimeMillis(),
                    error = e
                )
                syncMetaFlow.update {
                    it.copy(
                        isCloudSynced = false,
                        cloudSyncError = CloudSyncRepository.formatCloudSyncError(
                            "users/$userId/meta/syncState",
                            e
                        )
                    )
                }
            }

            launch {
                syncRepo.observeWatchlistSymbols(userId)
                    .catch { error ->
                        val firestoreErr = unwrapFirestoreError(error)
                        if (firestoreErr == null && error is CancellationException) throw error
                        val root = firestoreErr ?: error
                        handleFirestoreError(root, OperationType.LIST, "users/$userId/watchlist")
                        Log.w("ScreenerVM", "Watchlist cloud sync error", root)
                        syncMetaFlow.update {
                            it.copy(
                                isCloudSynced = false,
                                cloudSyncError = CloudSyncRepository.formatCloudSyncError(
                                    "users/$userId/watchlist",
                                    error
                                )
                            )
                        }
                    }
                    .collect { cloudSymbols ->
                        val pendingAddsSnapshot = synchronized(pendingWatchlistAdds) { pendingWatchlistAdds.toSet() }
                        val pendingRemovesSnapshot = synchronized(pendingWatchlistRemoves) { pendingWatchlistRemoves.toSet() }
                        // Reconcile pending local mutations so in-flight toggles are never overwritten by stale cloud snapshots
                        val reconciled = (cloudSymbols + pendingAddsSnapshot) - pendingRemovesSnapshot
                        if (reconciled.isEmpty() && latestWatchlistSymbols.isNotEmpty() && pendingRemovesSnapshot.isEmpty()) {
                            // Never wipe non-empty local watchlist with an empty cloud snapshot
                            syncMetaFlow.update { it.copy(isCloudSynced = true, cloudSyncError = null) }
                            return@collect
                        }
                        synchronized(pendingWatchlistAdds) { pendingWatchlistAdds.removeAll(cloudSymbols) }
                        synchronized(pendingWatchlistRemoves) { pendingWatchlistRemoves.removeAll { it !in cloudSymbols } }
                        if (reconciled != latestWatchlistSymbols) {
                            latestWatchlistSymbols = reconciled
                            runCatching { prefsRepository.replaceWatchlistFromCloud(reconciled) }
                                .onFailure { if (it is CancellationException) throw it }
                        }
                        syncMetaFlow.update { it.copy(isCloudSynced = true, cloudSyncError = null) }
                    }
            }

            launch {
                syncRepo.observeScreeners(userId)
                    .catch { error ->
                        val firestoreErr = unwrapFirestoreError(error)
                        if (firestoreErr == null && error is CancellationException) throw error
                        val root = firestoreErr ?: error
                        val failPath = (error as? com.example.data.repository.CloudPathException)?.collectionPath
                            ?: "users/$userId/screeners"
                        handleFirestoreError(root, OperationType.LIST, failPath)
                        Log.w("ScreenerVM", "Screener/tab cloud sync error on $failPath", root)
                        syncMetaFlow.update {
                            it.copy(
                                isCloudSynced = false,
                                cloudSyncError = CloudSyncRepository.formatCloudSyncError(
                                    failPath,
                                    error
                                )
                            )
                        }
                    }
                    .collect { bundle ->
                        val currentFilters = filterFlow.value
                        val activeId = activeSavedIdFlow.value
                        val prevActiveLocal = if (activeId != null) {
                            latestSavedScreeners.firstOrNull { it.id == activeId }
                        } else {
                            latestBuiltInConfigs[currentFilters.screenerTab]
                        }
                        val prevBaseline = prevActiveLocal?.toCriteria(query = currentFilters.query)
                            ?: defaultCriteriaForTab(currentFilters.screenerTab, query = currentFilters.query)
                        val prevLocalUpdatedAt = prevActiveLocal?.updatedAtMillis ?: 0L
                        val wasDirty = currentFilters != prevBaseline

                        val pendingBuiltInDeletesSnap = synchronized(pendingBuiltInDeletes) { pendingBuiltInDeletes.toSet() }
                        val pendingBuiltInRestoresSnap = synchronized(pendingBuiltInRestores) { pendingBuiltInRestores.toSet() }
                        val pendingSavedDeletesSnap = synchronized(pendingSavedDeletes) { pendingSavedDeletes.toSet() }

                        val reconciledDeletedBuiltIns = (bundle.deletedBuiltInTabs + pendingBuiltInDeletesSnap) - pendingBuiltInRestoresSnap
                        synchronized(pendingBuiltInDeletes) { pendingBuiltInDeletes.removeAll(bundle.deletedBuiltInTabs) }
                        synchronized(pendingBuiltInRestores) { pendingBuiltInRestores.removeAll { it !in bundle.deletedBuiltInTabs } }

                        val mergedTombstones = LinkedHashMap<String, Long>()
                        latestScreenerTombstones.forEach { (id, ts) ->
                            if (ts > 0L) mergedTombstones[id] = maxOf(mergedTombstones[id] ?: 0L, ts)
                        }
                        pendingSavedDeleteTimestamps.forEach { (id, ts) ->
                            if (ts > 0L) mergedTombstones[id] = maxOf(mergedTombstones[id] ?: 0L, ts)
                        }
                        bundle.deletedScreenerTimestamps.forEach { (id, ts) ->
                            if (ts > 0L) mergedTombstones[id] = maxOf(mergedTombstones[id] ?: 0L, ts)
                        }
                        pendingSavedDeleteTimestamps.entries.removeIf { (id, pendingTs) ->
                            val remoteTs = maxOf(
                                bundle.deletedScreenerTimestamps[id] ?: 0L,
                                bundle.deletedScreenerTimestamps[CloudSyncRepository.sanitizeDocId(id)] ?: 0L
                            )
                            remoteTs >= pendingTs
                        }

                        fun tombstoneFor(id: String): Long = maxOf(
                            mergedTombstones[id] ?: 0L,
                            mergedTombstones[CloudSyncRepository.sanitizeDocId(id)] ?: 0L
                        )

                        fun isBlockedByTombstone(screener: SavedScreener): Boolean {
                            if (com.example.domain.indicator.isMasterQualityScreener(screener)) return false
                            if (screener.isDeleted) return true
                            val tombTs = tombstoneFor(screener.id)
                            if (tombTs > 0L && screener.updatedAtMillis <= tombTs) return true
                            if (tombTs == 0L && (screener.id in pendingSavedDeletesSnap || screener.id in bundle.deletedTabIds || CloudSyncRepository.sanitizeDocId(screener.id) in bundle.deletedTabIds)) {
                                return true
                            }
                            return false
                        }

                        val remoteSavedById = bundle.savedScreeners
                            .filterNot(::isBlockedByTombstone)
                            .map { it.sanitizedForUi() }
                            .associateBy { it.id }
                        val localSavedById = latestSavedScreeners
                            .filterNot(::isBlockedByTombstone)
                            .associateBy { it.id }
                            .toMutableMap()
                        pendingSavedUpserts.forEach { (id, localScreener) ->
                            val tombTs = tombstoneFor(id)
                            val remote = remoteSavedById[id]
                            if (tombTs > 0L && localScreener.updatedAtMillis <= tombTs) {
                                pendingSavedUpserts.remove(id, localScreener)
                            } else if (!isBlockedByTombstone(localScreener)) {
                                if (remote != null && remote.updatedAtMillis >= localScreener.updatedAtMillis) {
                                    pendingSavedUpserts.remove(id, localScreener)
                                } else {
                                    localSavedById[id] = localScreener
                                }
                            }
                        }

                        val mergedSavedMap = LinkedHashMap<String, SavedScreener>()
                        val allSavedIds = LinkedHashSet<String>().apply {
                            addAll(remoteSavedById.keys)
                            addAll(localSavedById.keys)
                        }
                        for (id in allSavedIds) {
                            val remote = remoteSavedById[id]
                            val local = localSavedById[id]
                            val winner = mergeScreenerLww(local, remote)?.sanitizedForUi() ?: continue
                            if (!isBlockedByTombstone(winner)) {
                                mergedSavedMap[id] = winner
                            }
                        }
                        val cleanedSaved = com.example.domain.indicator.pinAndNormalizeMasterScreener(
                            mergedSavedMap.values.filterNot(::isBlockedByTombstone)
                        )

                        val localBuiltInsByTab = LinkedHashMap<GrowwScreenerTab, SavedScreener>()
                        latestBuiltInConfigs.forEach { (tab, cfg) ->
                            if (tab !in pendingBuiltInResets && tab !in reconciledDeletedBuiltIns) {
                                localBuiltInsByTab[tab] = cfg
                            }
                        }
                        pendingBuiltInUpserts.forEach { (tab, localCfg) ->
                            if (tab !in pendingBuiltInResets && tab !in reconciledDeletedBuiltIns) {
                                val remote = bundle.builtInConfigs[tab]
                                if (remote != null && remote.updatedAtMillis >= localCfg.updatedAtMillis) {
                                    pendingBuiltInUpserts.remove(tab, localCfg)
                                } else {
                                    localBuiltInsByTab[tab] = localCfg
                                }
                            }
                        }

                        val mergedBuiltIns = LinkedHashMap<GrowwScreenerTab, SavedScreener>()
                        val allTabs = LinkedHashSet<GrowwScreenerTab>().apply {
                            addAll(bundle.builtInConfigs.keys)
                            addAll(localBuiltInsByTab.keys)
                        }
                        for (tab in allTabs) {
                            if (tab in pendingBuiltInResets || tab in reconciledDeletedBuiltIns) continue
                            val winner = mergeScreenerLww(localBuiltInsByTab[tab], bundle.builtInConfigs[tab])?.sanitizedForUi()
                                ?: continue
                            mergedBuiltIns[tab] = winner
                        }
                        val cleanedBuiltIns: Map<GrowwScreenerTab, SavedScreener> = mergedBuiltIns

                        val prevSavedSnap = latestSavedScreeners
                        val prevBuiltInsSnap = latestBuiltInConfigs
                        val didScreenersChange = cleanedSaved != prevSavedSnap ||
                            cleanedBuiltIns != prevBuiltInsSnap ||
                            reconciledDeletedBuiltIns != latestDeletedBuiltInTabs ||
                            mergedTombstones != latestScreenerTombstones
                        latestSavedScreeners = cleanedSaved
                        latestBuiltInConfigs = cleanedBuiltIns
                        latestDeletedBuiltInTabs = reconciledDeletedBuiltIns
                        latestScreenerTombstones = mergedTombstones
                        runCatching {
                            prefsRepository.replaceScreenersAndDeletedTabsFromCloud(
                                saved = cleanedSaved,
                                builtIns = cleanedBuiltIns,
                                deletedBuiltIns = reconciledDeletedBuiltIns,
                                tombstones = mergedTombstones
                            )
                        }.onFailure { err ->
                            if (err is CancellationException) throw err
                            com.example.data.repository.SyncDiagnosticsStore.logPullFail("local_datastore_screeners", err)
                        }
                        reconcileCloudAlertIds(cleanedSaved, cleanedBuiltIns)
                        val maxRemoteTs = maxOf(
                            bundle.savedScreeners.maxOfOrNull { it.updatedAtMillis } ?: 0L,
                            bundle.builtInConfigs.values.maxOfOrNull { it.updatedAtMillis } ?: 0L
                        )
                        val maxLocalTs = maxOf(
                            prevSavedSnap.maxOfOrNull { it.updatedAtMillis } ?: 0L,
                            prevBuiltInsSnap.values.maxOfOrNull { it.updatedAtMillis } ?: 0L
                        )
                        com.example.data.repository.SyncDiagnosticsStore.logPullOk(
                            path = "users/$userId/screeners+tabs",
                            docCount = bundle.savedScreeners.size + bundle.builtInConfigs.size,
                            remoteUpdatedAt = maxRemoteTs,
                            localUpdatedAt = maxLocalTs,
                            action = if (didScreenersChange) "UPDATED" else "SKIPPED",
                            screenerCount = cleanedSaved.size
                        )

                        val remoteActiveUpdatedAt = if (activeId != null) {
                            remoteSavedById[activeId]?.updatedAtMillis ?: 0L
                        } else {
                            bundle.builtInConfigs[currentFilters.screenerTab]?.updatedAtMillis ?: 0L
                        }
                        val remoteIsStrictlyNewer = remoteActiveUpdatedAt > prevLocalUpdatedAt

                        if (!wasDirty || remoteIsStrictlyNewer || (activeId == null && currentFilters.screenerTab in reconciledDeletedBuiltIns)) {
                            if (activeId != null) {
                                val updatedCustom = cleanedSaved.firstOrNull { it.id == activeId }
                                if (updatedCustom != null) {
                                    val nextCriteria = updatedCustom.toCriteria(query = currentFilters.query)
                                    if (nextCriteria != currentFilters) {
                                        filterFlow.value = nextCriteria
                                        if (nextCriteria.timeframe != currentFilters.timeframe) {
                                            quoteHub?.updateActiveTimeframe(nextCriteria.timeframe)
                                        }
                                    }
                                    updatedCustom.tsTimeframe?.let { raw ->
                                        runCatching { ChartTimeframe.valueOf(raw) }.getOrNull()
                                    }?.let { activeTableTsTimeframe = it }
                                } else {
                                    val fallback = cleanedSaved.firstOrNull {
                                        com.example.domain.indicator.isDynamicSetupsScreenerId(it.id) ||
                                            it.name.equals("Dynamic Setups", ignoreCase = true)
                                    } ?: cleanedSaved.firstOrNull {
                                        com.example.domain.indicator.isMasterQualityScreener(it)
                                    } ?: cleanedSaved.firstOrNull()
                                    if (fallback != null) {
                                        allScreenersSelectedFlow.value = false
                                        activeSavedIdFlow.value = fallback.id
                                        val nextCriteria = fallback.toCriteria(query = currentFilters.query)
                                        filterFlow.value = nextCriteria
                                        quoteHub?.updateActiveTimeframe(nextCriteria.timeframe)
                                    } else {
                                        activeSavedIdFlow.value = null
                                        allScreenersSelectedFlow.value = true
                                    }
                                }
                            } else {
                                val tab = currentFilters.screenerTab
                                if (tab in reconciledDeletedBuiltIns) {
                                    val fallback = cleanedSaved.firstOrNull {
                                        com.example.domain.indicator.isDynamicSetupsScreenerId(it.id) ||
                                            it.name.equals("Dynamic Setups", ignoreCase = true)
                                    } ?: cleanedSaved.firstOrNull {
                                        com.example.domain.indicator.isMasterQualityScreener(it)
                                    } ?: cleanedSaved.firstOrNull()
                                    if (fallback != null) {
                                        allScreenersSelectedFlow.value = false
                                        activeSavedIdFlow.value = fallback.id
                                        val nextCriteria = fallback.toCriteria(query = currentFilters.query)
                                        filterFlow.value = nextCriteria
                                        quoteHub?.updateActiveTimeframe(nextCriteria.timeframe)
                                    } else {
                                        activeSavedIdFlow.value = null
                                        allScreenersSelectedFlow.value = true
                                    }
                                } else {
                                    val updatedBuiltIn = cleanedBuiltIns[tab]
                                    val nextCriteria = updatedBuiltIn
                                        ?.toCriteria(query = currentFilters.query)
                                        ?: defaultCriteriaForTab(tab, query = currentFilters.query)
                                    if (nextCriteria != currentFilters) {
                                        filterFlow.value = nextCriteria
                                        if (nextCriteria.timeframe != currentFilters.timeframe) {
                                            quoteHub?.updateActiveTimeframe(nextCriteria.timeframe)
                                        }
                                    }
                                    updatedBuiltIn?.tsTimeframe?.let { raw ->
                                        runCatching { ChartTimeframe.valueOf(raw) }.getOrNull()
                                    }?.let { activeTableTsTimeframe = it }
                                }
                            }
                        }

                        syncMetaFlow.update { it.copy(isCloudSynced = true, cloudSyncError = null) }
                    }
            }

            masterQualityRepository?.let { qRepo ->
                launch {
                    syncRepo.observeMasterQualityPool(userId)
                        .catch { error ->
                            val firestoreErr = unwrapFirestoreError(error)
                            if (firestoreErr == null && error is CancellationException) throw error
                            com.example.data.repository.SyncDiagnosticsStore.logPullFail("users/$userId/master_quality/latest", error)
                            Log.w("ScreenerVM", "Master Quality cloud sync error: ${error.message}")
                            syncMetaFlow.update {
                                it.copy(
                                    isCloudSynced = false,
                                    cloudSyncError = CloudSyncRepository.formatCloudSyncError(
                                        "users/$userId/master_quality/latest",
                                        error
                                    )
                                )
                            }
                        }
                        .collect { remotePool ->
                            hasReceivedInitialCloudMqSnapshot = true
                            val (_, localTs) = qRepo.getLastScanMeta()
                            if (remotePool == null || remotePool.activeSymbols.isEmpty()) {
                                com.example.data.repository.SyncDiagnosticsStore.logPullOk(
                                    path = "users/$userId/master_quality/latest",
                                    docCount = 0,
                                    remoteUpdatedAt = 0L,
                                    localUpdatedAt = localTs,
                                    action = "SKIPPED",
                                    mqActiveCount = qualitySummaryFlow.value.activeCount
                                )
                                return@collect
                            }
                            val universeStocks = latestStocksForQuality.ifEmpty {
                                runCatching { marketRepository.observeStocks().first() }.getOrDefault(emptyList())
                            }
                            val applied = runCatching {
                                qRepo.applyRemoteActiveSymbols(
                                    scanDate = remotePool.scanDate,
                                    activeSymbols = remotePool.activeSymbols,
                                    remoteUpdatedAtMillis = remotePool.updatedAtMillis,
                                    universeStocks = universeStocks,
                                    forceApplyIfDifferent = false
                                )
                            }.onFailure { err ->
                                if (err is CancellationException) throw err
                                com.example.data.repository.SyncDiagnosticsStore.logPullFail("users/$userId/master_quality/latest(apply)", err)
                            }.getOrNull()
                            if (applied != null) {
                                qualitySummaryFlow.value = applied
                                com.example.data.repository.SyncDiagnosticsStore.logPullOk(
                                    path = "users/$userId/master_quality/latest",
                                    docCount = remotePool.activeSymbols.size,
                                    remoteUpdatedAt = remotePool.updatedAtMillis,
                                    localUpdatedAt = localTs,
                                    action = "UPDATED",
                                    mqActiveCount = applied.activeCount
                                )
                            } else {
                                com.example.data.repository.SyncDiagnosticsStore.logPullOk(
                                    path = "users/$userId/master_quality/latest",
                                    docCount = remotePool.activeSymbols.size,
                                    remoteUpdatedAt = remotePool.updatedAtMillis,
                                    localUpdatedAt = localTs,
                                    action = "SKIPPED",
                                    mqActiveCount = qualitySummaryFlow.value.activeCount
                                )
                            }
                        }
                }
            }

            launch {
                var didSeedLocalHistory = false
                syncRepo.observeAlertHistory(userId)
                    .catch { error ->
                        val firestoreErr = unwrapFirestoreError(error)
                        if (firestoreErr == null && error is CancellationException) throw error
                        Log.w("ScreenerVM", "Alert history cloud sync error: ${error.message}")
                    }
                    .collect { cloudItems ->
                        val merged = runCatching {
                            prefsRepository.mergeNewStockAlertHistoryFromCloud(cloudItems)
                        }.getOrNull() ?: return@collect
                        if (!didSeedLocalHistory) {
                            didSeedLocalHistory = true
                            val cloudById = cloudItems.associateBy { it.id }
                            val toPush = merged.filter { item ->
                                val remote = cloudById[item.id]
                                remote == null || item.detectedAtMillis > remote.detectedAtMillis
                            }
                            if (toPush.isNotEmpty()) {
                                launch {
                                    runCatching { syncRepo.upsertAlertHistoryEntries(userId, toPush) }
                                }
                            }
                        }
                        if (cloudItems.size >= com.example.notifications.ScreenerNewStockAlertTracker.MAX_ALERT_HISTORY_ITEMS) {
                            launch {
                                runCatching { syncRepo.pruneAlertHistoryOverflow(userId) }
                            }
                        }
                    }
            }
        }
    }

    fun toggleAutoLive() {
        val next = !syncMetaFlow.value.isAutoLiveEnabled
        syncMetaFlow.update { it.copy(isAutoLiveEnabled = next) }
        viewModelScope.launch {
            runCatching { prefsRepository.setGrowAutoRefreshEnabled(next) }
                .onFailure { if (it is CancellationException) throw it }
        }
        if (next) {
            refreshMarket(
                timeframe = filterFlow.value.timeframe,
                silent = true,
                liveQuoteOnly = true,
                priorityQuoteOnly = true,
                prioritySymbols = latestVisibleScreenerSymbols +
                    latestWatchlistSymbols +
                    latestPortfolioSymbols +
                    latestAlertSymbols
            )
        }
    }

    fun setAutoRefreshIntervalSec(seconds: Int) {
        val clamped = seconds.coerceIn(2, 60)
        syncMetaFlow.update {
            it.copy(
                isAutoLiveEnabled = true,
                autoRefreshIntervalSec = clamped
            )
        }
        viewModelScope.launch {
            runCatching {
                prefsRepository.setGrowAutoRefreshIntervalSec(clamped)
                if (clamped <= 3) {
                    prefsRepository.saveDataSaverEnabled(false)
                } else if (clamped >= 10) {
                    prefsRepository.saveDataSaverEnabled(true)
                }
            }.onFailure { if (it is CancellationException) throw it }
        }
        refreshMarket(
            timeframe = filterFlow.value.timeframe,
            silent = true,
            liveQuoteOnly = true,
            priorityQuoteOnly = true,
            prioritySymbols = latestVisibleScreenerSymbols +
                latestWatchlistSymbols +
                latestPortfolioSymbols +
                latestAlertSymbols
        )
    }

    fun setAfterHoursAutoEnabled(enabled: Boolean) {
        syncMetaFlow.update { it.copy(isAfterHoursAutoEnabled = enabled) }
        viewModelScope.launch {
            runCatching { prefsRepository.setGrowAutoRefreshAfterHours(enabled) }
                .onFailure { if (it is CancellationException) throw it }
        }
        if (enabled && syncMetaFlow.value.isAutoLiveEnabled) {
            refreshMarket(
                timeframe = filterFlow.value.timeframe,
                silent = true,
                liveQuoteOnly = true,
                priorityQuoteOnly = true,
                prioritySymbols = latestVisibleScreenerSymbols +
                    latestWatchlistSymbols +
                    latestPortfolioSymbols +
                    latestAlertSymbols
            )
        }
    }

    fun clearActionFeedback() {
        syncMetaFlow.update { it.copy(actionFeedback = null) }
    }

    fun refreshMarket(
        timeframe: ChartTimeframe = filterFlow.value.timeframe,
        silent: Boolean = false,
        liveQuoteOnly: Boolean = false,
        priorityQuoteOnly: Boolean = false,
        prioritySymbols: Set<String> = latestVisibleScreenerSymbols +
            latestWatchlistSymbols +
            latestPortfolioSymbols +
            latestAlertSymbols
    ) {
        if (!syncInFlight.compareAndSet(false, true)) return
        if (!silent) {
            quoteHub?.triggerImmediatePoll(
                extraSymbols = prioritySymbols,
                forceRefresh = true
            )
        }
        viewModelScope.launch {
            try {
                syncMetaFlow.update {
                    it.copy(
                        isRefreshing = !silent,
                        statusMessage = if (silent) it.statusMessage else null
                    )
                }
                when (
                    val result = marketRepository.refreshMarket(
                        timeframe = timeframe,
                        liveQuoteOnly = liveQuoteOnly,
                        priorityQuoteOnly = priorityQuoteOnly,
                        prioritySymbols = prioritySymbols
                    )
                ) {
                    is MarketSyncResult.LiveSuccess -> {
                        val completedAt = System.currentTimeMillis()
                        quoteHub?.notifyExternalPollResult(
                            updatedCount = 1,
                            exchangeTimestampMillis = marketRepository.getLatestExchangeTimestampMillis(),
                            fetchedAtMillis = completedAt
                        )
                        syncMetaFlow.update {
                            it.copy(
                                isRefreshing = false,
                                isLiveFeed = true,
                                isOffline = false,
                                statusMessage = null,
                                hasCompletedInitialSync = true,
                                lastVerifiedPollMillis = maxOf(it.lastVerifiedPollMillis, completedAt)
                            )
                        }
                    }
                    is MarketSyncResult.PartialOrCached -> {
                        syncMetaFlow.update {
                            it.copy(
                                isRefreshing = false,
                                isLiveFeed = false,
                                isOffline = false,
                                statusMessage = result.message,
                                hasCompletedInitialSync = true
                            )
                        }
                    }
                    is MarketSyncResult.Error -> {
                        syncMetaFlow.update {
                            it.copy(
                                isRefreshing = false,
                                isLiveFeed = false,
                                isOffline = true,
                                statusMessage = result.message,
                                hasCompletedInitialSync = true
                            )
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("ScreenerViewModel", "Market refresh failed: ${e.message}", e)
                syncMetaFlow.update {
                    it.copy(
                        isRefreshing = false,
                        isLiveFeed = false,
                        isOffline = true,
                        statusMessage = "Unable to refresh live market feed. Showing cached data if available.",
                        hasCompletedInitialSync = true
                    )
                }
            } finally {
                syncInFlight.set(false)
            }
        }
    }

    private fun refreshTimeframeFast(timeframe: ChartTimeframe) {
        val hasLoadedUniverse = uiState.value.allStocks.isNotEmpty()
        if (hasLoadedUniverse) {
            refreshMarket(
                timeframe = timeframe,
                silent = true,
                liveQuoteOnly = true,
                priorityQuoteOnly = true,
                prioritySymbols = latestVisibleScreenerSymbols +
                    latestWatchlistSymbols +
                    latestPortfolioSymbols +
                    latestAlertSymbols
            )
        } else {
            refreshMarket(timeframe, silent = false)
        }
    }

    private fun computeAllScreenersDashboard(
        effectiveStocks: List<IntradayStock>,
        screenerUniverseStocks: List<IntradayStock>,
        qualityActiveStocksBySymbol: Map<String, com.example.data.local.QualityFundamentalStock>,
        savedScreeners: List<SavedScreener>,
        builtInConfigs: Map<GrowwScreenerTab, SavedScreener>,
        deletedBuiltInTabs: Set<GrowwScreenerTab>,
        screenerAlertIds: Set<String>
    ): Pair<List<AllScreenerCardSummary>, Map<String, Int>> {
        val mqPoolStocks = com.example.data.repository.MasterQualityRepository
            .filterAndOverlayCachedFundamentals(effectiveStocks, qualityActiveStocksBySymbol)
        val summaries = ArrayList<AllScreenerCardSummary>()
        val symbolCounts = HashMap<String, Int>()

        fun evaluateEntry(
            id: String,
            name: String,
            criteria: ScreenerCriteria,
            basePoolMode: String,
            isAlertEnabled: Boolean,
            isBuiltIn: Boolean,
            builtInTab: GrowwScreenerTab?,
            savedScreener: SavedScreener?
        ) {
            val normalizedPool = com.example.domain.model.ScreenerBasePool.normalize(basePoolMode)
            val evalStocks = when {
                normalizedPool == com.example.domain.model.ScreenerBasePool.MASTER_QUALITY -> mqPoolStocks
                criteria.marketCapMin == MarketCapMinFilter.ALL -> effectiveStocks
                else -> screenerUniverseStocks
            }
            val matched = runCatching {
                ScreenerEvaluator.filterAndSort(evalStocks, criteria, alreadyDeduplicated = true)
            }.getOrDefault(emptyList())
            val matchedGroupsMap = runCatching {
                ScreenerEvaluator.computeMatchedGroupsBySymbol(matched, criteria.conditionConfig)
            }.getOrDefault(emptyMap())
            val cfg = criteria.conditionConfig
            val activeGroups = cfg.filterGroups.filter { g -> g.enabled && g.conditions.any { it.enabled } }
            val subGroups = if (activeGroups.isNotEmpty()) {
                activeGroups.map { group ->
                    val groupMatches = matched.filter { stock ->
                        runCatching {
                            ScreenerEvaluator.evaluateFilterGroups(stock, listOf(group), ConditionLogic.AND)
                        }.getOrDefault(false)
                    }
                    AllScreenerSubGroupSummary(
                        groupId = group.groupId,
                        title = group.title.trim().ifBlank { "Sub-Screener" },
                        matchedStocks = groupMatches
                    )
                }
            } else {
                emptyList()
            }
            for (stock in matched) {
                val key = ScreenerNewStockAlertTracker.alertHistorySymbolKey(stock.metadata.symbol)
                symbolCounts[key] = (symbolCounts[key] ?: 0) + 1
            }
            summaries.add(
                AllScreenerCardSummary(
                    id = id,
                    name = name,
                    totalCount = matched.size,
                    universeCount = evalStocks.size,
                    isAlertEnabled = isAlertEnabled,
                    isBuiltIn = isBuiltIn,
                    builtInTab = builtInTab,
                    savedScreener = savedScreener,
                    groupJoinMode = cfg.groupJoinMode,
                    subGroups = subGroups,
                    matchedStocks = matched,
                    matchedGroupsBySymbol = matchedGroupsMap
                )
            )
        }

        // Custom & dynamic screeners first (excluding Master Quality Screener, which stays separate)
        for (saved in savedScreeners) {
            if (saved.isDeleted || com.example.domain.indicator.isMasterQualityScreener(saved)) continue
            evaluateEntry(
                id = saved.id,
                name = saved.name,
                criteria = saved.toCriteria(),
                basePoolMode = saved.basePoolMode,
                isAlertEnabled = saved.id in screenerAlertIds,
                isBuiltIn = false,
                builtInTab = null,
                savedScreener = saved
            )
        }
        // Keep only Master Quality Screener, Dynamic Setups, and user-saved custom screeners in All Screeners.
        return summaries to symbolCounts
    }

    fun selectAllScreenersTab() {
        atlasLiveSelectedFlow.value = false
        allScreenersSelectedFlow.value = true
        openedFromAllScreenersFlow.value = false
    }

    fun openScreenerFromAllScreeners(summary: AllScreenerCardSummary) {
        allScreenersSelectedFlow.value = false
        atlasLiveSelectedFlow.value = false
        openedFromAllScreenersFlow.value = true
        val saved = summary.savedScreener
        val builtInTab = summary.builtInTab
        when {
            !summary.isBuiltIn && saved != null -> applySavedScreenerInternal(saved, clearOrigin = false)
            builtInTab != null -> selectScreenerTabInternal(builtInTab, clearOrigin = false)
            saved != null -> applySavedScreenerInternal(saved, clearOrigin = false)
        }
    }

    fun backToAllScreeners() {
        openedFromAllScreenersFlow.value = false
        atlasLiveSelectedFlow.value = false
        allScreenersSelectedFlow.value = true
    }

    fun selectAtlasLiveTab() {
        allScreenersSelectedFlow.value = false
        openedFromAllScreenersFlow.value = false
        atlasLiveSelectedFlow.value = true
    }

    fun selectScreenerTab(tab: GrowwScreenerTab) {
        selectScreenerTabInternal(tab, clearOrigin = true)
    }

    private fun selectScreenerTabInternal(tab: GrowwScreenerTab, clearOrigin: Boolean) {
        atlasLiveSelectedFlow.value = false
        allScreenersSelectedFlow.value = false
        if (clearOrigin) openedFromAllScreenersFlow.value = false
        val prevTimeframe = filterFlow.value.timeframe
        val currentQuery = filterFlow.value.query
        activeSavedIdFlow.value = null
        val savedConfig = latestBuiltInConfigs[tab]
        val nextCriteria = savedConfig?.toCriteria(query = currentQuery)
            ?: defaultCriteriaForTab(tab, query = currentQuery)
        filterFlow.value = nextCriteria
        quoteHub?.updateActiveTimeframe(nextCriteria.timeframe)
        if (nextCriteria.timeframe != prevTimeframe) {
            refreshTimeframeFast(nextCriteria.timeframe)
        }
        val displayName = savedConfig?.name?.trim()?.takeIf { it.isNotEmpty() } ?: tab.label
        viewModelScope.launch {
            searchHistoryRepository?.recordScreenerSelection(
                screenerId = tab.name,
                screenerName = displayName,
                isCustom = false
            )
        }
    }

    fun applySavedScreener(saved: SavedScreener) {
        applySavedScreenerInternal(saved, clearOrigin = true)
    }

    private fun applySavedScreenerInternal(saved: SavedScreener, clearOrigin: Boolean) {
        atlasLiveSelectedFlow.value = false
        allScreenersSelectedFlow.value = false
        if (clearOrigin) openedFromAllScreenersFlow.value = false
        val prevTimeframe = filterFlow.value.timeframe
        val currentQuery = filterFlow.value.query
        val baseCriteria = saved.toCriteria(query = currentQuery)
        filterFlow.value = if (com.example.domain.indicator.isMasterQualityScreener(saved)) {
            baseCriteria.copy(
                screenerTab = GrowwScreenerTab.INTRADAY,
                marketCapMin = MarketCapMinFilter.ALL,
                selectedPresets = emptySet(),
                selectedCaps = emptySet(),
                selectedSectors = emptySet(),
                selectedPriceRanges = emptySet(),
                selectedRsiZones = emptySet(),
                selectedMacdFilters = emptySet(),
                selectedChanges = emptySet(),
                selectedVolWeekAvgs = emptySet(),
                selected52WHighs = emptySet(),
                selected52WLows = emptySet(),
                selectedTsRatings = emptySet(),
                selectedFsRatings = emptySet()
            )
        } else {
            baseCriteria
        }
        activeSavedIdFlow.value = saved.id
        quoteHub?.updateActiveTimeframe(saved.timeframe)
        if (saved.timeframe != prevTimeframe) {
            refreshTimeframeFast(saved.timeframe)
        }
        viewModelScope.launch {
            searchHistoryRepository?.recordScreenerSelection(
                screenerId = saved.id,
                screenerName = saved.name,
                isCustom = true
            )
        }
    }

    private fun ScreenerCriteria.normalizedForSave(): ScreenerCriteria {
        val sanitizedCfg = conditionConfig.sanitizedNumericValues()
        val hasAdvancedConditions = sanitizedCfg.isCustomized ||
            sanitizedCfg.hasFilterGroups() ||
            sanitizedCfg.shareholdingPdfEnabled ||
            sanitizedCfg.returnPeriodEnabled ||
            sanitizedCfg.marginScoreEnabled ||
            sanitizedCfg.volumeEnabled ||
            sanitizedCfg.volumeSmaEnabled ||
            sanitizedCfg.technicalScoreEnabled ||
            sanitizedCfg.fundamentalScoreEnabled ||
            sanitizedCfg.priceIndicatorsEnabled ||
            sanitizedCfg.unifiedScoreGateEnabled ||
            sanitizedCfg.dynamicIndicatorsEnabled
        val effectiveGroups = if (hasAdvancedConditions) {
            sanitizedCfg.toEffectiveFilterGroups().map { group ->
                // Preserve exact enabled state of every condition explicitly; never silently disable active rules.
                group.copy(
                    enabled = group.enabled,
                    conditions = group.conditions.map { inst ->
                        inst.copy(enabled = inst.enabled)
                    }
                )
            }
        } else {
            sanitizedCfg.filterGroups
        }
        val effectiveConfig = sanitizedCfg.copy(
            isCustomized = hasAdvancedConditions,
            filterGroups = effectiveGroups
        )
        val syncedRoot = if (hasAdvancedConditions) {
            effectiveConfig.rootNode ?: effectiveConfig.toEffectiveRootNode()
        } else {
            effectiveConfig.rootNode
        }
        return copy(
            conditionConfig = effectiveConfig.copy(rootNode = syncedRoot)
        )
    }

    fun saveActiveScreener(customName: String? = null) {
        conditionSyncJob?.cancel()
        conditionSyncJob = null
        val current = filterFlow.value.normalizedForSave()
        filterFlow.value = current
        val activeId = activeSavedIdFlow.value
        val now = System.currentTimeMillis()
        viewModelScope.launch {
            try {
                if (activeId != null) {
                    val existing = latestSavedScreeners.firstOrNull { it.id == activeId }
                    val finalName = customName?.trim()?.takeIf { it.isNotEmpty() }
                        ?: existing?.name
                        ?: current.defaultSaveName()
                    val isMaster = com.example.domain.indicator.isMasterQualityScreenerId(activeId) ||
                        existing?.isSystemMaster == true
                    val bumpedNow = maxOf(
                        now,
                        (existing?.updatedAtMillis ?: 0L) + 1L,
                        (latestScreenerTombstones[activeId] ?: 0L) + 1L
                    )
                    val updated = current.toSavedScreener(
                        id = activeId,
                        name = finalName,
                        createdAtMillis = existing?.createdAtMillis ?: now
                    ).copy(
                        sortOrder = if (isMaster) 9999 else (existing?.sortOrder ?: latestSavedScreeners.size).coerceIn(0, 9998),
                        isDeleted = false,
                        deletedAtMillis = 0L,
                        isSystemMaster = isMaster,
                        canDelete = !isMaster,
                        basePoolMode = if (isMaster) {
                            com.example.domain.model.ScreenerBasePool.FULL_UNIVERSE
                        } else {
                            com.example.domain.model.ScreenerBasePool.normalize(existing?.basePoolMode ?: current.basePoolMode)
                        },
                        alertEnabled = if (isMaster) false else (existing?.alertEnabled ?: true),
                        updatedAtMillis = bumpedNow,
                        tsTimeframe = activeTableTsTimeframe?.name ?: existing?.tsTimeframe
                    )
                    pendingSavedDeletes.remove(updated.id)
                    pendingSavedDeleteTimestamps.remove(updated.id)
                    latestScreenerTombstones = latestScreenerTombstones - updated.id
                    pendingSavedUpserts[updated.id] = updated
                    latestSavedScreeners = com.example.domain.indicator.pinAndNormalizeMasterScreener(
                        latestSavedScreeners.filterNot { it.id == updated.id } + updated
                    )
                    prefsRepository.clearScreenerTombstone(updated.id)
                    prefsRepository.saveScreener(updated)
                    runCatching { prefsRepository.saveActiveScreenerSnapshot(updated) }
                    syncScreenerToCloud(updated, isBuiltIn = false)
                    if (isMaster) {
                        val repo = masterQualityRepository
                        if (repo != null) {
                            val fullUniverse = loadFullUniverseWithPdfOverlay()
                            when (val result = repo.reevaluateFromCacheWithResult(updated, fullUniverse)) {
                                is com.example.data.repository.MasterQualityScanResult.Saved -> {
                                    val summary = result.summary
                                    qualitySummaryFlow.value = summary
                                    if (summary.activeCount > 1) {
                                        syncMasterQualitySymbolsToCloud(summary.lastRefreshedDate, summary.lastEvaluatedAtMillis)
                                    }
                                    syncMetaFlow.update {
                                        it.copy(
                                            actionFeedback = "Saved \"$finalName\" • ${summary.activeCount} active, ${summary.removedCount} removed"
                                        )
                                    }
                                }
                                is com.example.data.repository.MasterQualityScanResult.Aborted -> {
                                    syncMetaFlow.update {
                                        it.copy(actionFeedback = result.userMessage)
                                    }
                                }
                                com.example.data.repository.MasterQualityScanResult.SkippedUpToDate -> {
                                    syncMetaFlow.update { it.copy(actionFeedback = "Saved \"$finalName\"") }
                                }
                            }
                        } else {
                            syncMetaFlow.update { it.copy(actionFeedback = "Saved \"$finalName\"") }
                        }
                    } else {
                        syncMetaFlow.update { it.copy(actionFeedback = "Saved \"$finalName\"") }
                    }
                } else {
                    val tab = current.screenerTab
                    val existing = latestBuiltInConfigs[tab]
                    val finalName = customName?.trim()?.takeIf { it.isNotEmpty() }
                        ?: existing?.name?.trim()?.takeIf { it.isNotEmpty() }
                        ?: tab.label
                    val config = current.toSavedScreener(
                        id = CloudSyncRepository.builtInDocId(tab),
                        name = finalName,
                        createdAtMillis = existing?.createdAtMillis ?: now
                    ).copy(
                        sortOrder = (existing?.sortOrder ?: tab.ordinal).coerceIn(0, 9998),
                        isDeleted = false,
                        basePoolMode = com.example.domain.model.ScreenerBasePool.normalize(
                            existing?.basePoolMode ?: current.basePoolMode
                        ),
                        alertEnabled = existing?.alertEnabled ?: (ScreenerNewStockAlertTracker.builtInAlertId(tab) in latestScreenerAlertIds),
                        updatedAtMillis = now,
                        tsTimeframe = activeTableTsTimeframe?.name ?: existing?.tsTimeframe
                    )
                    pendingBuiltInResets.remove(tab)
                    pendingBuiltInDeletes.remove(tab)
                    pendingBuiltInUpserts[tab] = config
                    latestBuiltInConfigs = latestBuiltInConfigs + (tab to config)
                    prefsRepository.saveBuiltInScreenerConfig(tab, config)
                    runCatching { prefsRepository.saveActiveScreenerSnapshot(config) }
                    syncScreenerToCloud(config, isBuiltIn = true)
                    syncMetaFlow.update { it.copy(actionFeedback = "Saved \"$finalName\"") }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("ScreenerViewModel", "Failed to save active screener: ${e.message}", e)
                syncMetaFlow.update { it.copy(actionFeedback = "Unable to save screener right now") }
            }
        }
    }

    fun renameBuiltInScreener(tab: GrowwScreenerTab, newName: String) {
        val cleanName = newName.trim().ifEmpty { tab.label }
        val isCurrentlyActive = activeSavedIdFlow.value == null && filterFlow.value.screenerTab == tab
        val existing = latestBuiltInConfigs[tab]
        val baseCriteria = if (isCurrentlyActive) {
            filterFlow.value.let {
                it.copy(conditionConfig = it.conditionConfig.sanitizedNumericValues())
            }
        } else {
            existing?.toCriteria() ?: defaultCriteriaForTab(tab)
        }
        val now = System.currentTimeMillis()
        val config = baseCriteria.toSavedScreener(
            id = CloudSyncRepository.builtInDocId(tab),
            name = cleanName,
            createdAtMillis = existing?.createdAtMillis ?: now
        ).copy(
            sortOrder = (existing?.sortOrder ?: tab.ordinal).coerceIn(0, 9998),
            isDeleted = false,
            basePoolMode = com.example.domain.model.ScreenerBasePool.normalize(
                existing?.basePoolMode ?: baseCriteria.basePoolMode
            ),
            alertEnabled = existing?.alertEnabled ?: (ScreenerNewStockAlertTracker.builtInAlertId(tab) in latestScreenerAlertIds),
            updatedAtMillis = now
        )
        viewModelScope.launch {
            try {
                pendingBuiltInResets.remove(tab)
                pendingBuiltInDeletes.remove(tab)
                pendingBuiltInUpserts[tab] = config
                latestBuiltInConfigs = latestBuiltInConfigs + (tab to config)
                prefsRepository.saveBuiltInScreenerConfig(tab, config)
                syncScreenerToCloud(config, isBuiltIn = true)
                syncMetaFlow.update { it.copy(actionFeedback = "Renamed to \"$cleanName\"") }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("ScreenerViewModel", "Failed to rename prebuilt screener: ${e.message}", e)
                syncMetaFlow.update { it.copy(actionFeedback = "Unable to rename screener right now") }
            }
        }
    }

    fun deleteBuiltInScreener(tab: GrowwScreenerTab) {
        val displayName = latestBuiltInConfigs[tab]?.name?.trim()?.takeIf { it.isNotEmpty() } ?: tab.label
        val nextDeleted = latestDeletedBuiltInTabs + tab
        latestDeletedBuiltInTabs = nextDeleted
        pendingBuiltInUpserts.remove(tab)
        pendingBuiltInRestores.remove(tab)
        pendingBuiltInDeletes.add(tab)
        if (activeSavedIdFlow.value == null && filterFlow.value.screenerTab == tab) {
            val nextTab = GrowwScreenerTab.entries.firstOrNull { it !in nextDeleted }
            if (nextTab != null) {
                selectScreenerTab(nextTab)
            } else {
                val fallbackCustom = latestSavedScreeners.firstOrNull()
                if (fallbackCustom != null) {
                    applySavedScreener(fallbackCustom)
                }
            }
        }
        viewModelScope.launch {
            try {
                prefsRepository.deleteBuiltInScreenerTab(tab)
                prefsRepository.setScreenerAlertEnabled(
                    ScreenerNewStockAlertTracker.builtInAlertId(tab),
                    false
                )
                deleteBuiltInFromCloud(tab)
                syncMetaFlow.update { it.copy(actionFeedback = "Deleted \"$displayName\"") }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("ScreenerViewModel", "Failed to delete prebuilt screener: ${e.message}", e)
                syncMetaFlow.update { it.copy(actionFeedback = "Unable to delete screener right now") }
            }
        }
    }

    fun restoreBuiltInScreeners() {
        latestDeletedBuiltInTabs = emptySet()
        pendingBuiltInDeletes.clear()
        pendingBuiltInRestores.addAll(GrowwScreenerTab.entries)
        viewModelScope.launch {
            try {
                prefsRepository.restoreAllBuiltInScreenerTabs()
                val syncRepo = cloudSyncRepository
                val uid = currentUserId
                if (syncRepo != null && uid != null) {
                    syncRepo.restoreAllBuiltInScreeners(uid)
                    pendingBuiltInRestores.clear()
                    syncMetaFlow.update { it.copy(isCloudSynced = true, cloudSyncError = null) }
                }
                syncMetaFlow.update { it.copy(actionFeedback = "Restored prebuilt screeners") }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("ScreenerViewModel", "Failed to restore prebuilt screeners: ${e.message}", e)
                val uid = currentUserId
                if (uid != null) {
                    syncMetaFlow.update {
                        it.copy(
                            isCloudSynced = false,
                            cloudSyncError = CloudSyncRepository.formatCloudSyncError("users/$uid/meta/deletedTabs", e)
                        )
                    }
                }
            }
        }
    }

    fun createNewScreenerWithDefaultGroups(name: String, enableAlert: Boolean = true) {
        val defaultCfg = defaultChartinkScreenerConditionConfig().sanitizedNumericValues()
        val base = filterFlow.value.copy(
            conditionLogic = ConditionLogic.AND,
            conditionMatchMode = ConditionMatchMode.ALL,
            minMatchCount = 1,
            marketCapMin = MarketCapMinFilter.ABOVE_1000_CR,
            conditionConfig = defaultCfg
        )
        filterFlow.value = base
        saveAsNewScreener(name = name, enableAlert = enableAlert)
    }

    fun saveAsNewScreener(name: String, enableAlert: Boolean = true) {
        val safeCurrent = filterFlow.value.normalizedForSave()
        filterFlow.value = safeCurrent
        val cleanName = name.trim().ifEmpty { safeCurrent.defaultSaveName() }
        val now = System.currentTimeMillis()
        val id = "scr_$now"
        val nonMasterMaxOrder = latestSavedScreeners
            .filterNot { com.example.domain.indicator.isMasterQualityScreener(it) }
            .maxOfOrNull { it.sortOrder } ?: 0
        val saved = safeCurrent.toSavedScreener(
            id = id,
            name = cleanName,
            createdAtMillis = now
        ).copy(
            sortOrder = (nonMasterMaxOrder + 1).coerceIn(0, 9998),
            isDeleted = false,
            isSystemMaster = false,
            canDelete = true,
            basePoolMode = com.example.domain.model.ScreenerBasePool.MASTER_QUALITY,
            alertEnabled = enableAlert,
            updatedAtMillis = now
        )
        viewModelScope.launch {
            try {
                pendingSavedDeletes.remove(saved.id)
                pendingSavedDeleteTimestamps.remove(saved.id)
                latestScreenerTombstones = latestScreenerTombstones - saved.id
                pendingSavedUpserts[saved.id] = saved
                latestSavedScreeners = com.example.domain.indicator.pinAndNormalizeMasterScreener(
                    latestSavedScreeners.filterNot { it.id == saved.id } + saved
                )
                prefsRepository.clearScreenerTombstone(saved.id)
                prefsRepository.saveScreener(saved)
                runCatching { prefsRepository.saveActiveScreenerSnapshot(saved) }
                if (enableAlert) {
                    freshlyArmedScreenerIds.add(id)
                }
                prefsRepository.setScreenerAlertEnabled(id, enableAlert)
                activeSavedIdFlow.value = id
                syncScreenerToCloud(saved, isBuiltIn = false)
                val feedback = if (enableAlert) {
                    if (MarketHoursUtil.isIndianMarketOpen()) {
                        "Created \"$cleanName\" • Live alert active"
                    } else {
                        "Created \"$cleanName\" • Alert active during live market hours"
                    }
                } else {
                    "Created \"$cleanName\""
                }
                syncMetaFlow.update { it.copy(actionFeedback = feedback) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("ScreenerViewModel", "Failed to create saved screener: ${e.message}", e)
                syncMetaFlow.update { it.copy(actionFeedback = "Unable to save new screener right now") }
            }
        }
    }

    private fun resolveScreenerDisplayName(screenerId: String): String? {
        val builtInTab = ScreenerNewStockAlertTracker.builtInTabFromAlertId(screenerId)
        if (builtInTab != null) {
            return latestBuiltInConfigs[builtInTab]?.name?.trim()?.takeIf { it.isNotEmpty() }
                ?: builtInTab.label
        }
        return latestSavedScreeners.firstOrNull { it.id == screenerId }?.name
    }

    private suspend fun reconcileCloudAlertIds(
        savedScreeners: List<SavedScreener>,
        builtInConfigs: Map<GrowwScreenerTab, SavedScreener>
    ) {
        val masterId = com.example.domain.indicator.MASTER_QUALITY_SCREENER_ID
        val alertIdsToEnable = linkedSetOf<String>()
        val alertIdsToDisable = linkedSetOf<String>(masterId)
        for (saved in savedScreeners) {
            if (pendingSavedUpserts.containsKey(saved.id)) continue
            if (com.example.domain.indicator.isMasterQualityScreener(saved) || saved.isDeleted) {
                alertIdsToDisable.add(saved.id)
            } else if (saved.alertEnabled) {
                alertIdsToEnable.add(saved.id)
            } else {
                alertIdsToDisable.add(saved.id)
            }
        }
        for ((tab, cfg) in builtInConfigs) {
            if (pendingBuiltInUpserts.containsKey(tab)) continue
            val builtInId = ScreenerNewStockAlertTracker.builtInAlertId(tab)
            if (cfg.alertEnabled) {
                alertIdsToEnable.add(builtInId)
            } else {
                alertIdsToDisable.add(builtInId)
            }
        }
        runCatching {
            prefsRepository.syncAlertIdsFromCloud(
                alertIdsToEnable = alertIdsToEnable,
                alertIdsToDisable = alertIdsToDisable
            )
        }.onFailure { if (it is CancellationException) throw it }
    }

    private suspend fun persistAndSyncScreenerAlertFlag(screenerId: String, enabled: Boolean) {
        if (com.example.domain.indicator.isMasterQualityScreenerId(screenerId)) return
        val builtInTab = ScreenerNewStockAlertTracker.builtInTabFromAlertId(screenerId)
        if (builtInTab != null) {
            val existing = latestBuiltInConfigs[builtInTab]
            val baseCriteria = existing?.toCriteria() ?: defaultCriteriaForTab(builtInTab)
            val updated = (existing ?: baseCriteria.toSavedScreener(
                id = CloudSyncRepository.builtInDocId(builtInTab),
                name = builtInTab.label,
                createdAtMillis = System.currentTimeMillis()
            )).copy(
                sortOrder = (existing?.sortOrder ?: builtInTab.ordinal).coerceIn(0, 9998),
                isDeleted = false,
                basePoolMode = com.example.domain.model.ScreenerBasePool.normalize(
                    existing?.basePoolMode ?: baseCriteria.basePoolMode
                ),
                alertEnabled = enabled,
                updatedAtMillis = System.currentTimeMillis()
            )
            pendingBuiltInResets.remove(builtInTab)
            pendingBuiltInDeletes.remove(builtInTab)
            pendingBuiltInUpserts[builtInTab] = updated
            latestBuiltInConfigs = latestBuiltInConfigs + (builtInTab to updated)
            prefsRepository.saveBuiltInScreenerConfig(builtInTab, updated)
            syncScreenerToCloud(updated, isBuiltIn = true)
        } else {
            val existing = latestSavedScreeners.firstOrNull { it.id == screenerId } ?: return
            if (com.example.domain.indicator.isMasterQualityScreener(existing)) return
            val updated = existing.copy(
                alertEnabled = enabled,
                updatedAtMillis = System.currentTimeMillis()
            )
            pendingSavedDeletes.remove(updated.id)
            pendingSavedUpserts[updated.id] = updated
            latestSavedScreeners = com.example.domain.indicator.pinAndNormalizeMasterScreener(
                latestSavedScreeners.map { if (it.id == updated.id) updated else it }
            )
            prefsRepository.saveScreener(updated)
            syncScreenerToCloud(updated, isBuiltIn = false)
        }
    }

    fun setSavedScreenerAlert(screenerId: String, enabled: Boolean) {
        if (com.example.domain.indicator.isMasterQualityScreenerId(screenerId)) return
        val screenerName = resolveScreenerDisplayName(screenerId)
        viewModelScope.launch {
            try {
                if (enabled) {
                    freshlyArmedScreenerIds.add(screenerId)
                } else {
                    freshlyArmedScreenerIds.remove(screenerId)
                }
                prefsRepository.setScreenerAlertEnabled(screenerId, enabled)
                persistAndSyncScreenerAlertFlag(screenerId, enabled)
                val label = screenerName?.let { "\"$it\"" } ?: "screener"
                val feedback = if (enabled) {
                    if (MarketHoursUtil.isIndianMarketOpen()) {
                        "Sound alarm ON for $label (live)"
                    } else {
                        "Sound alarm ON for $label • fires 9:00 AM–3:30 PM IST"
                    }
                } else {
                    "Sound alarm OFF for $label"
                }
                syncMetaFlow.update { it.copy(actionFeedback = feedback) }
                if (enabled && MarketHoursUtil.isIndianMarketOpen() && !syncMetaFlow.value.isRefreshing) {
                    refreshMarket(
                        timeframe = filterFlow.value.timeframe,
                        silent = true,
                        liveQuoteOnly = true,
                        priorityQuoteOnly = false
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("ScreenerViewModel", "Failed to update screener alert: ${e.message}", e)
            }
        }
    }

    fun toggleSavedScreenerAlert(screenerId: String) {
        if (com.example.domain.indicator.isMasterQualityScreenerId(screenerId)) return
        val screenerName = resolveScreenerDisplayName(screenerId)
        viewModelScope.launch {
            try {
                val nextEnabled = prefsRepository.toggleScreenerAlert(screenerId)
                if (nextEnabled) {
                    freshlyArmedScreenerIds.add(screenerId)
                } else {
                    freshlyArmedScreenerIds.remove(screenerId)
                }
                persistAndSyncScreenerAlertFlag(screenerId, nextEnabled)
                val label = screenerName?.let { "\"$it\"" } ?: "screener"
                val feedback = if (nextEnabled) {
                    if (MarketHoursUtil.isIndianMarketOpen()) {
                        "Sound alarm ON for $label (live)"
                    } else {
                        "Sound alarm ON for $label • fires 9:00 AM–3:30 PM IST"
                    }
                } else {
                    "Sound alarm OFF for $label"
                }
                syncMetaFlow.update { it.copy(actionFeedback = feedback) }
                if (nextEnabled && MarketHoursUtil.isIndianMarketOpen() && !syncMetaFlow.value.isRefreshing) {
                    refreshMarket(
                        timeframe = filterFlow.value.timeframe,
                        silent = true,
                        liveQuoteOnly = true,
                        priorityQuoteOnly = false
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("ScreenerViewModel", "Failed to toggle screener alert: ${e.message}", e)
            }
        }
    }

    fun deleteSavedScreener(id: String) {
        val target = latestSavedScreeners.firstOrNull { it.id == id }
        if (com.example.domain.indicator.isMasterQualityScreenerId(id) ||
            target?.isSystemMaster == true ||
            target?.canDelete == false
        ) {
            syncMetaFlow.update { it.copy(actionFeedback = "Master Quality Screener cannot be deleted") }
            return
        }
        val deletedName = target?.name
        val deletedAt = System.currentTimeMillis()
        pendingSavedUpserts.remove(id)
        pendingSavedDeletes.add(id)
        pendingSavedDeleteTimestamps[id] = deletedAt
        latestScreenerTombstones = latestScreenerTombstones + (id to maxOf(latestScreenerTombstones[id] ?: 0L, deletedAt))
        latestSavedScreeners = latestSavedScreeners.filterNot { it.id == id }
        if (activeSavedIdFlow.value == id) {
            val fallback = latestSavedScreeners.firstOrNull {
                com.example.domain.indicator.isDynamicSetupsScreenerId(it.id) ||
                    it.name.equals("Dynamic Setups", ignoreCase = true)
            } ?: latestSavedScreeners.firstOrNull {
                com.example.domain.indicator.isMasterQualityScreener(it)
            } ?: latestSavedScreeners.firstOrNull()
            if (fallback != null) {
                applySavedScreener(fallback)
            } else {
                activeSavedIdFlow.value = null
                selectAllScreenersTab()
            }
        }
        viewModelScope.launch {
            try {
                prefsRepository.deleteSavedScreener(id, deletedAt)
                deleteScreenerFromCloud(id, deletedAt)
                if (deletedName != null) {
                    syncMetaFlow.update { it.copy(actionFeedback = "Deleted \"$deletedName\"") }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("ScreenerViewModel", "Failed to delete saved screener: ${e.message}", e)
            }
        }
    }

    fun resetActiveScreenerToDefault() {
        val activeId = activeSavedIdFlow.value
        val currentQuery = filterFlow.value.query
        if (activeId != null) {
            val saved = latestSavedScreeners.firstOrNull { it.id == activeId }
            if (saved != null) {
                filterFlow.value = saved.toCriteria(query = currentQuery)
            }
        } else {
            val tab = filterFlow.value.screenerTab
            viewModelScope.launch {
                try {
                    pendingBuiltInUpserts.remove(tab)
                    pendingBuiltInResets.add(tab)
                    prefsRepository.resetBuiltInScreenerConfig(tab)
                    deleteBuiltInFromCloud(tab)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w("ScreenerViewModel", "Failed to reset built-in screener: ${e.message}", e)
                }
            }
            val prevTf = filterFlow.value.timeframe
            val reset = defaultCriteriaForTab(tab, query = currentQuery)
            filterFlow.value = reset
            quoteHub?.updateActiveTimeframe(reset.timeframe)
            if (reset.timeframe != prevTf) {
                refreshTimeframeFast(reset.timeframe)
            }
        }
    }

    private suspend fun syncScreenerToCloud(
        screener: SavedScreener,
        isBuiltIn: Boolean,
        preserveZeroUpdatedAt: Boolean = false
    ) {
        val syncRepo = cloudSyncRepository ?: return
        val uid = currentUserId ?: return
        val path = if (isBuiltIn) {
            "users/$uid/screeners/${CloudSyncRepository.builtInDocId(screener.screenerTab)}"
        } else {
            "users/$uid/screeners/${CloudSyncRepository.sanitizeDocId(screener.id)}"
        }
        try {
            syncRepo.saveScreener(
                userId = uid,
                screener = screener,
                isBuiltIn = isBuiltIn,
                preserveZeroUpdatedAt = preserveZeroUpdatedAt
            )
            if (isBuiltIn) {
                pendingBuiltInUpserts.remove(screener.screenerTab, screener)
            } else {
                pendingSavedUpserts.remove(screener.id, screener)
            }
            syncMetaFlow.update { it.copy(isCloudSynced = true, cloudSyncError = null) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            syncMetaFlow.update {
                it.copy(
                    isCloudSynced = false,
                    cloudSyncError = CloudSyncRepository.formatCloudSyncError(path, e)
                )
            }
        }
    }

    private suspend fun deleteScreenerFromCloud(
        screenerId: String,
        deletedAtMillis: Long = System.currentTimeMillis()
    ) {
        val syncRepo = cloudSyncRepository ?: return
        val uid = currentUserId ?: return
        val path = "users/$uid/screeners/${CloudSyncRepository.sanitizeDocId(screenerId)}"
        try {
            syncRepo.deleteScreener(uid, screenerId, deletedAtMillis)
            pendingSavedDeletes.remove(screenerId)
            syncMetaFlow.update { it.copy(isCloudSynced = true, cloudSyncError = null) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            syncMetaFlow.update {
                it.copy(
                    isCloudSynced = false,
                    cloudSyncError = CloudSyncRepository.formatCloudSyncError(path, e)
                )
            }
        }
    }

    private suspend fun deleteBuiltInFromCloud(tab: GrowwScreenerTab) {
        val syncRepo = cloudSyncRepository ?: return
        val uid = currentUserId ?: return
        val path = "users/$uid/tabs/${CloudSyncRepository.tabDocId(tab)}"
        try {
            syncRepo.deleteBuiltInScreener(uid, tab)
            pendingBuiltInResets.remove(tab)
            pendingBuiltInDeletes.remove(tab)
            syncMetaFlow.update { it.copy(isCloudSynced = true, cloudSyncError = null) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            syncMetaFlow.update {
                it.copy(
                    isCloudSynced = false,
                    cloudSyncError = CloudSyncRepository.formatCloudSyncError(path, e)
                )
            }
        }
    }

    fun selectTimeframe(timeframe: ChartTimeframe) {
        val current = filterFlow.value
        if (current.timeframe == timeframe) {
            quoteHub?.updateActiveTimeframe(timeframe)
            return
        }
        val nextCriteria = current.copy(timeframe = timeframe)
        filterFlow.value = nextCriteria
        quoteHub?.updateActiveTimeframe(timeframe)
        refreshTimeframeFast(timeframe)

        // Persist timeframe directly on the currently active screener model and sync to Firestore
        val activeId = activeSavedIdFlow.value
        val now = System.currentTimeMillis()
        viewModelScope.launch {
            try {
                if (activeId != null) {
                    val existing = latestSavedScreeners.firstOrNull { it.id == activeId }
                    if (existing != null) {
                        val updated = existing.copy(timeframe = timeframe, updatedAtMillis = now)
                        pendingSavedDeletes.remove(updated.id)
                        pendingSavedUpserts[updated.id] = updated
                        latestSavedScreeners = latestSavedScreeners.map { if (it.id == updated.id) updated else it }
                        prefsRepository.saveScreener(updated)
                        runCatching { prefsRepository.saveActiveScreenerSnapshot(updated) }
                        syncScreenerToCloud(updated, isBuiltIn = false)
                    }
                } else {
                    val tab = nextCriteria.screenerTab
                    val existing = latestBuiltInConfigs[tab]
                    val updated = if (existing != null) {
                        existing.copy(timeframe = timeframe, isDeleted = false, updatedAtMillis = now)
                    } else {
                        nextCriteria.toSavedScreener(
                            id = CloudSyncRepository.builtInDocId(tab),
                            name = tab.label,
                            createdAtMillis = now
                        ).copy(sortOrder = tab.ordinal, isDeleted = false, updatedAtMillis = now)
                    }
                    pendingBuiltInResets.remove(tab)
                    pendingBuiltInDeletes.remove(tab)
                    pendingBuiltInUpserts[tab] = updated
                    latestBuiltInConfigs = latestBuiltInConfigs + (tab to updated)
                    prefsRepository.saveBuiltInScreenerConfig(tab, updated)
                    runCatching { prefsRepository.saveActiveScreenerSnapshot(updated) }
                    syncScreenerToCloud(updated, isBuiltIn = true)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("ScreenerViewModel", "Failed to persist per-screener timeframe: ${e.message}", e)
            }
        }
    }

    fun toggleConditionLogic() {
        filterFlow.update { current ->
            val nextMode = if (current.effectiveMatchMode == ConditionMatchMode.ALL) {
                ConditionMatchMode.ANY
            } else {
                ConditionMatchMode.ALL
            }
            val nextLogic = if (nextMode == ConditionMatchMode.ALL) ConditionLogic.AND else ConditionLogic.OR
            current.copy(
                conditionLogic = nextLogic,
                conditionMatchMode = nextMode,
                conditionConfig = current.conditionConfig.copy(overallMatchMode = nextMode)
            )
        }
    }

    fun setConditionLogic(logic: ConditionLogic) {
        val nextMode = if (logic == ConditionLogic.AND) ConditionMatchMode.ALL else ConditionMatchMode.ANY
        setConditionMatchMode(nextMode)
    }

    fun setConditionMatchMode(mode: ConditionMatchMode, minCount: Int? = null) {
        filterFlow.update { current ->
            val defaultN = when {
                minCount != null -> minCount.coerceAtLeast(1)
                current.effectiveMinMatchCount > 1 -> current.effectiveMinMatchCount
                current.activeConditionCountForMatch >= 2 -> 2
                else -> 1
            }
            val nextLogic = if (mode == ConditionMatchMode.ALL) ConditionLogic.AND else ConditionLogic.OR
            current.copy(
                conditionLogic = nextLogic,
                conditionMatchMode = mode,
                minMatchCount = defaultN,
                conditionConfig = current.conditionConfig.copy(
                    overallMatchMode = mode,
                    overallMinMatchCount = defaultN
                )
            )
        }
    }

    fun setMinMatchCount(count: Int) {
        val clamped = count.coerceAtLeast(1)
        filterFlow.update { current ->
            current.copy(
                conditionLogic = ConditionLogic.OR,
                conditionMatchMode = ConditionMatchMode.AT_LEAST_N,
                minMatchCount = clamped,
                conditionConfig = current.conditionConfig.copy(
                    overallMatchMode = ConditionMatchMode.AT_LEAST_N,
                    overallMinMatchCount = clamped
                )
            )
        }
    }

    fun updateMarketCapMin(filter: MarketCapMinFilter) {
        filterFlow.update {
            val enabled = filter != MarketCapMinFilter.ALL
            val nextRules = if (enabled) {
                listOf(
                    MarketCapConditionRule(
                        id = "mcap_1",
                        operator = RuleComparisonOperator.GREATER_THAN,
                        minCr = filter.minCrores.toDouble(),
                        maxCr = 50000.0
                    )
                )
            } else {
                it.conditionConfig.marketCapRules
            }
            it.copy(
                marketCapMin = filter,
                conditionConfig = it.conditionConfig.copy(
                    marketCapEnabled = enabled,
                    marketCapMin = filter,
                    marketCapRules = nextRules
                )
            )
        }
    }

    fun toggleMin1000Cr() {
        filterFlow.update { current ->
            val currentlyActive = if (current.conditionConfig.isCustomized) {
                current.conditionConfig.marketCapEnabled
            } else {
                current.marketCapMin != MarketCapMinFilter.ALL
            }
            val nextEnabled = !currentlyActive
            val nextMin = if (nextEnabled) MarketCapMinFilter.ABOVE_1000_CR else MarketCapMinFilter.ALL
            val nextRules = if (nextEnabled && current.conditionConfig.marketCapRules.none { it.enabled }) {
                defaultMarketCapRules()
            } else {
                current.conditionConfig.marketCapRules
            }
            current.copy(
                marketCapMin = nextMin,
                conditionConfig = current.conditionConfig.copy(
                    marketCapEnabled = nextEnabled,
                    marketCapMin = nextMin,
                    marketCapRules = nextRules
                )
            )
        }
    }

    fun setViewMode(mode: ScreenerViewMode) {
        viewModeFlow.value = mode
    }

    fun updateQuery(query: String) {
        filterFlow.update { it.copy(query = query) }
    }

    fun togglePreset(preset: ScreenerPreset) {
        filterFlow.update { state ->
            if (preset == ScreenerPreset.ALL_ACTIVE) {
                state.copy(
                    selectedPresets = emptySet(),
                    sortOption = defaultCriteriaForTab(state.screenerTab).sortOption
                )
            } else {
                val updated = state.selectedPresets.toggle(preset)
                val defaultSort = when {
                    updated.size == 1 && preset == ScreenerPreset.TOP_LOSERS -> SortOption.CHANGE_ASC
                    updated.size == 1 && preset == ScreenerPreset.VOLUME_SHOCKERS -> SortOption.VOL_WEEK_AVG_DESC
                    updated.size == 1 && preset == ScreenerPreset.STRONG_BUY_TS -> SortOption.TECH_SCORE_DESC
                    updated.size == 1 && preset == ScreenerPreset.STRONG_FUNDAMENTALS -> SortOption.FUND_SCORE_DESC
                    updated.size == 1 && preset == ScreenerPreset.NEAR_DAY_HIGH -> SortOption.DOWN_52W_HIGH_DESC
                    else -> state.sortOption
                }
                state.copy(selectedPresets = updated, sortOption = defaultSort)
            }
        }
    }

    fun toggleCap(cap: MarketCapCategory?) {
        filterFlow.update {
            it.copy(selectedCaps = if (cap == null) emptySet() else it.selectedCaps.toggle(cap))
        }
    }

    fun toggleSector(sector: String) {
        filterFlow.update {
            it.copy(selectedSectors = if (sector == "All") emptySet() else it.selectedSectors.toggle(sector))
        }
    }

    fun toggleRsiZone(zone: RsiZone) {
        filterFlow.update {
            it.copy(selectedRsiZones = if (zone == RsiZone.ALL) emptySet() else it.selectedRsiZones.toggle(zone))
        }
    }

    fun toggleMacdFilter(macd: MacdSignalFilter) {
        filterFlow.update {
            it.copy(selectedMacdFilters = if (macd == MacdSignalFilter.ALL) emptySet() else it.selectedMacdFilters.toggle(macd))
        }
    }

    fun toggleChangeFilter(filter: ChangePercentFilter) {
        filterFlow.update {
            it.copy(selectedChanges = if (filter == ChangePercentFilter.ALL) emptySet() else it.selectedChanges.toggle(filter))
        }
    }

    fun toggleVolWeekAvgFilter(filter: VolumeWeekAvgFilter) {
        filterFlow.update {
            it.copy(selectedVolWeekAvgs = if (filter == VolumeWeekAvgFilter.ALL) emptySet() else it.selectedVolWeekAvgs.toggle(filter))
        }
    }

    fun toggleWeek52HighFilter(filter: Week52HighFilter) {
        filterFlow.update {
            it.copy(selected52WHighs = if (filter == Week52HighFilter.ALL) emptySet() else it.selected52WHighs.toggle(filter))
        }
    }

    fun toggleWeek52LowFilter(filter: Week52LowFilter) {
        filterFlow.update {
            it.copy(selected52WLows = if (filter == Week52LowFilter.ALL) emptySet() else it.selected52WLows.toggle(filter))
        }
    }

    fun toggleTsRating(rating: ScoreRating?) {
        filterFlow.update {
            it.copy(selectedTsRatings = if (rating == null) emptySet() else it.selectedTsRatings.toggle(rating))
        }
    }

    fun toggleFsRating(rating: ScoreRating?) {
        filterFlow.update {
            it.copy(selectedFsRatings = if (rating == null) emptySet() else it.selectedFsRatings.toggle(rating))
        }
    }

    fun togglePriceRange(range: PriceRangeFilter?) {
        filterFlow.update {
            it.copy(selectedPriceRanges = if (range == null) emptySet() else it.selectedPriceRanges.toggle(range))
        }
    }

    fun updateSortOption(sort: SortOption) {
        filterFlow.update { it.copy(sortOption = sort) }
    }

    fun updateBaseScreenerTab(tab: GrowwScreenerTab) {
        filterFlow.update { it.copy(screenerTab = tab) }
    }

    fun updateConditionConfig(transform: (ScreenerConditionConfig) -> ScreenerConditionConfig) {
        val targetSavedId = activeSavedIdFlow.value
        val editedAtMillis = System.currentTimeMillis()
        var nextSnapshot: ScreenerCriteria? = null
        filterFlow.update { current ->
            val updated = runCatching {
                transform(current.conditionConfig)
                    .withoutRemovedConditions()
                    .sanitizedNumericValues()
                    .copy(isCustomized = true)
            }.onFailure { err ->
                Log.w("ScreenerViewModel", "Condition update skipped due to error: ${err.message}")
            }.getOrElse { current.conditionConfig }
            val nextLogic = if (updated.overallMatchMode == ConditionMatchMode.ALL) {
                ConditionLogic.AND
            } else {
                ConditionLogic.OR
            }
            current.copy(
                conditionLogic = nextLogic,
                conditionMatchMode = updated.overallMatchMode,
                minMatchCount = updated.overallMinMatchCount.coerceAtLeast(1),
                marketCapMin = updated.marketCapMin,
                conditionConfig = updated
            ).also { nextSnapshot = it }
        }
        val snapshot = nextSnapshot ?: return
        scheduleActiveScreenerConditionSync(
            snapshotCriteria = snapshot,
            targetSavedId = targetSavedId,
            editedAtMillis = editedAtMillis
        )
    }

    private fun scheduleActiveScreenerConditionSync(
        snapshotCriteria: ScreenerCriteria,
        targetSavedId: String?,
        editedAtMillis: Long
    ) {
        conditionSyncJob?.cancel()
        conditionSyncJob = viewModelScope.launch(Dispatchers.IO) {
            delay(450L)
            try {
                if (targetSavedId != null) {
                    val existing = latestSavedScreeners.firstOrNull { it.id == targetSavedId } ?: return@launch
                    val isMaster = com.example.domain.indicator.isMasterQualityScreenerId(targetSavedId) || existing.isSystemMaster
                    val updated = snapshotCriteria.toSavedScreener(
                        id = existing.id,
                        name = existing.name,
                        createdAtMillis = existing.createdAtMillis
                    ).copy(
                        sortOrder = if (isMaster) 9999 else existing.sortOrder.coerceIn(0, 9998),
                        isDeleted = false,
                        isSystemMaster = isMaster,
                        canDelete = !isMaster,
                        basePoolMode = if (isMaster) {
                            com.example.domain.model.ScreenerBasePool.FULL_UNIVERSE
                        } else {
                            com.example.domain.model.ScreenerBasePool.normalize(existing.basePoolMode)
                        },
                        alertEnabled = if (isMaster) false else existing.alertEnabled,
                        updatedAtMillis = editedAtMillis,
                        tsTimeframe = activeTableTsTimeframe?.name ?: existing.tsTimeframe
                    )
                    pendingSavedDeletes.remove(updated.id)
                    pendingSavedUpserts[updated.id] = updated
                    latestSavedScreeners = com.example.domain.indicator.pinAndNormalizeMasterScreener(
                        latestSavedScreeners.map { if (it.id == updated.id) updated else it }
                    )
                    prefsRepository.saveScreener(updated)
                    syncScreenerToCloud(updated, isBuiltIn = false)
                } else {
                    val tab = snapshotCriteria.screenerTab
                    val existing = latestBuiltInConfigs[tab]
                    val updated = snapshotCriteria.toSavedScreener(
                        id = CloudSyncRepository.builtInDocId(tab),
                        name = existing?.name?.trim()?.takeIf { it.isNotEmpty() } ?: tab.label,
                        createdAtMillis = existing?.createdAtMillis ?: editedAtMillis
                    ).copy(
                        sortOrder = (existing?.sortOrder ?: tab.ordinal).coerceIn(0, 9998),
                        isDeleted = false,
                        basePoolMode = com.example.domain.model.ScreenerBasePool.normalize(
                            existing?.basePoolMode ?: snapshotCriteria.basePoolMode
                        ),
                        alertEnabled = existing?.alertEnabled ?: (ScreenerNewStockAlertTracker.builtInAlertId(tab) in latestScreenerAlertIds),
                        updatedAtMillis = editedAtMillis,
                        tsTimeframe = activeTableTsTimeframe?.name ?: existing?.tsTimeframe
                    )
                    pendingBuiltInResets.remove(tab)
                    pendingBuiltInDeletes.remove(tab)
                    pendingBuiltInUpserts[tab] = updated
                    latestBuiltInConfigs = latestBuiltInConfigs + (tab to updated)
                    prefsRepository.saveBuiltInScreenerConfig(tab, updated)
                    syncScreenerToCloud(updated, isBuiltIn = true)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("ScreenerViewModel", "Debounced condition sync failed: ${e.message}")
            }
        }
    }

    fun setTableTsTimeframe(timeframe: ChartTimeframe) {
        if (activeTableTsTimeframe == timeframe) return
        activeTableTsTimeframe = timeframe
        val targetSavedId = activeSavedIdFlow.value
        val now = System.currentTimeMillis()
        viewModelScope.launch(Dispatchers.IO) {
            try {
                if (targetSavedId != null) {
                    val existing = latestSavedScreeners.firstOrNull { it.id == targetSavedId } ?: return@launch
                    if (existing.tsTimeframe == timeframe.name) return@launch
                    val updated = existing.copy(tsTimeframe = timeframe.name, updatedAtMillis = now)
                    pendingSavedDeletes.remove(updated.id)
                    pendingSavedUpserts[updated.id] = updated
                    latestSavedScreeners = com.example.domain.indicator.pinAndNormalizeMasterScreener(
                        latestSavedScreeners.map { if (it.id == updated.id) updated else it }
                    )
                    prefsRepository.saveScreener(updated)
                    syncScreenerToCloud(updated, isBuiltIn = false)
                } else {
                    val tab = filterFlow.value.screenerTab
                    val existing = latestBuiltInConfigs[tab]
                    if (existing?.tsTimeframe == timeframe.name) return@launch
                    val updated = (existing ?: filterFlow.value.toSavedScreener(
                        id = CloudSyncRepository.builtInDocId(tab),
                        name = tab.label,
                        createdAtMillis = now
                    )).copy(
                        sortOrder = (existing?.sortOrder ?: tab.ordinal).coerceIn(0, 9998),
                        isDeleted = false,
                        tsTimeframe = timeframe.name,
                        updatedAtMillis = now
                    )
                    pendingBuiltInResets.remove(tab)
                    pendingBuiltInDeletes.remove(tab)
                    pendingBuiltInUpserts[tab] = updated
                    latestBuiltInConfigs = latestBuiltInConfigs + (tab to updated)
                    prefsRepository.saveBuiltInScreenerConfig(tab, updated)
                    syncScreenerToCloud(updated, isBuiltIn = true)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("ScreenerViewModel", "Failed to sync table TS timeframe: ${e.message}")
            }
        }
    }

    private fun Double.safeFinite(fallback: Double): Double =
        if (this.isFinite()) this.coerceIn(-1e12, 1e12) else fallback

    private fun ScreenerConditionConfig.sanitizedNumericValues(): ScreenerConditionConfig = copy(
        overallMinMatchCount = overallMinMatchCount.coerceAtLeast(1),
        marketCapMinMatchCount = marketCapMinMatchCount.coerceIn(1, marketCapRules.size.coerceAtLeast(1)),
        volumeRulesMinMatchCount = volumeRulesMinMatchCount.coerceIn(1, volumeRules.size.coerceAtLeast(1)),
        technicalScoreMinMatchCount = technicalScoreMinMatchCount.coerceIn(1, technicalScoreRules.size.coerceAtLeast(1)),
        fundamentalGrowthMinMatchCount = fundamentalGrowthMinMatchCount.coerceIn(1, fundamentalGrowthRules.size.coerceAtLeast(1)),
        downFrom52WHighMinMatchCount = downFrom52WHighMinMatchCount.coerceIn(1, downFrom52WHighRules.size.coerceAtLeast(1)),
        upFrom52WLowMinMatchCount = upFrom52WLowMinMatchCount.coerceIn(1, upFrom52WLowRules.size.coerceAtLeast(1)),
        priceVsMaMinMatchCount = priceVsMaMinMatchCount.coerceIn(1, priceVsMaRules.size.coerceAtLeast(1)),
        maCrossMinMatchCount = maCrossMinMatchCount.coerceIn(1, maCrossRules.size.coerceAtLeast(1)),
        priceIndicatorsMinMatchCount = priceIndicatorsMinMatchCount.coerceIn(1, priceIndicatorRules.size.coerceAtLeast(1)),
        marketCapRules = marketCapRules.take(20).map { r ->
            r.copy(
                minCr = r.minCr.safeFinite(1000.0).coerceAtLeast(0.0),
                maxCr = r.maxCr.safeFinite(50000.0).coerceAtLeast(0.0)
            )
        },
        volumeRules = volumeRules.take(20).map { r ->
            r.copy(
                candlesAgo = r.candlesAgo.coerceIn(0, 50),
                smaPeriod = r.smaPeriod.coerceIn(1, 200),
                multiplier = r.multiplier.safeFinite(2.0).coerceAtLeast(0.01),
                vgThreshold = r.vgThreshold?.safeFinite(r.vgMetric?.defaultThreshold ?: 50.0)
            )
        },
        technicalScoreRules = technicalScoreRules.take(20).map { r ->
            r.copy(minScore = r.minScore?.coerceIn(0, 100))
        },
        fundamentalGrowthRules = fundamentalGrowthRules.take(20).map { r ->
            r.copy(
                minGrowthPercent = r.minGrowthPercent.safeFinite(10.0),
                maxGrowthPercent = r.maxGrowthPercent.safeFinite(100.0)
            )
        },
        downFrom52WHighRules = downFrom52WHighRules.take(20).map { r ->
            r.copy(
                thresholdPercent = r.thresholdPercent.safeFinite(5.0).coerceAtLeast(0.0),
                maxThresholdPercent = r.maxThresholdPercent.safeFinite(20.0).coerceAtLeast(0.0)
            )
        },
        upFrom52WLowRules = upFrom52WLowRules.take(20).map { r ->
            r.copy(
                thresholdPercent = r.thresholdPercent.safeFinite(15.0).coerceAtLeast(0.0),
                maxThresholdPercent = r.maxThresholdPercent.safeFinite(60.0).coerceAtLeast(0.0)
            )
        },
        priceVsMaRules = priceVsMaRules.take(20).map { r ->
            r.copy(
                period = r.period.coerceIn(1, 500),
                multiplier = r.multiplier.safeFinite(1.0).coerceAtLeast(0.01)
            )
        },
        maCrossRules = maCrossRules.take(20).map { r ->
            r.copy(
                leftPeriod = r.leftPeriod?.coerceIn(1, 500),
                rightPeriod = r.rightPeriod?.coerceIn(1, 500)
            )
        },
        priceIndicatorRules = priceIndicatorRules.take(20).map { r ->
            r.copy(
                left = r.left.copy(
                    period = r.left.period.coerceIn(1, 500),
                    candleOffset = r.left.candleOffset?.coerceIn(0, 500),
                    rangeLength = r.left.rangeLength.coerceIn(1, 500)
                ),
                right = r.right.copy(
                    period = r.right.period.coerceIn(1, 500),
                    candleOffset = r.right.candleOffset?.coerceIn(0, 500),
                    rangeLength = r.right.rangeLength.coerceIn(1, 500)
                )
            )
        },
        priceRangeMin = priceRangeMin?.takeIf { it.isFinite() && it >= 0.0 },
        priceRangeMax = priceRangeMax?.takeIf { it.isFinite() && it >= 0.0 },
        shareholdingPdfThresholdPct = shareholdingPdfThresholdPct.safeFinite(0.0).coerceIn(-100.0, 100.0),
        shareholdingQoqMinMatchCount = shareholdingQoqMinMatchCount.coerceIn(1, shareholdingQoqRules.size.coerceAtLeast(1)),
        shareholdingQoqRules = shareholdingQoqRules.take(20).map { r ->
            r.copy(
                thresholdPct = r.thresholdPct.safeFinite(0.0).coerceIn(-100.0, 100.0)
            )
        },
        returnPeriodMinMatchCount = returnPeriodMinMatchCount.coerceIn(1, returnPeriodRules.size.coerceAtLeast(1)),
        returnPeriodRules = returnPeriodRules.take(20).map { r ->
            r.copy(
                thresholdPercent = r.thresholdPercent.safeFinite(0.0).coerceIn(-1000.0, 100000.0)
            )
        },
        marginScoreMinMatchCount = marginScoreMinMatchCount.coerceIn(1, marginScoreRules.size.coerceAtLeast(1)),
        marginScoreRules = marginScoreRules.take(20).map { r ->
            r.copy(
                threshold = r.threshold.safeFinite(0.0).coerceIn(-200.0, 200.0)
            )
        },
        volumeSmaMinMatchCount = volumeSmaMinMatchCount.coerceIn(1, volumeSmaRules.size.coerceAtLeast(1)),
        volumeSmaRules = volumeSmaRules.take(20).map { r ->
            r.copy(
                smaPeriod = r.smaPeriod.coerceIn(1, 200),
                thresholdVolume = r.thresholdVolume.safeFinite(50_000.0).coerceAtLeast(0.0)
            )
        },
        dynamicIndicatorsMinMatchCount = dynamicIndicatorsMinMatchCount.coerceIn(1, dynamicIndicatorRules.size.coerceAtLeast(1)),
        dynamicIndicatorRules = dynamicIndicatorRules.take(25).map { r ->
            r.copy(
                period = r.period.coerceIn(2, 200),
                emaPeriod = r.emaPeriod.coerceIn(2, 200),
                compareEmaPeriod = r.compareEmaPeriod.coerceIn(2, 200),
                minValue = r.minValue?.takeIf { it.isFinite() },
                maxValue = r.maxValue?.takeIf { it.isFinite() }
            )
        },
        filterGroups = filterGroups.take(25).map { group ->
            val sanitizedConditions = group.conditions.take(25).map { inst ->
                inst.applySectionConfig(inst.toSectionConfig().sanitizedNumericValuesFlat())
            }
            val activeMax = sanitizedConditions.count { it.enabled }.coerceAtLeast(1)
            group.copy(
                minPassN = group.minPassN.coerceIn(1, activeMax),
                conditions = sanitizedConditions
            )
        }
    )

    private fun ScreenerConditionConfig.sanitizedNumericValuesFlat(): ScreenerConditionConfig =
        copy(filterGroups = emptyList()).sanitizedNumericValues()

    private fun SavedScreener.sanitizedForUi(): SavedScreener = copy(
        selectedPresets = emptyList(),
        selectedCaps = emptyList(),
        selectedSectors = emptyList(),
        selectedRsiZones = emptyList(),
        selectedMacdFilters = emptyList(),
        selectedChanges = emptyList(),
        selectedPriceRanges = emptyList(),
        conditionConfig = conditionConfig.withoutRemovedConditions()
    )

    fun resetConditionConfig() {
        conditionSyncJob?.cancel()
        conditionSyncJob = null
        val activeId = activeSavedIdFlow.value
        val currentQuery = filterFlow.value.query
        if (activeId != null) {
            val saved = latestSavedScreeners.firstOrNull { it.id == activeId }
            val isMaster = com.example.domain.indicator.isMasterQualityScreenerId(activeId) ||
                com.example.domain.indicator.isMasterQualityScreener(saved)
            val target = if (isMaster) {
                com.example.domain.indicator.defaultMasterQualityScreener(System.currentTimeMillis())
            } else {
                saved
            }
            if (target != null) {
                val rawCriteria = target.toCriteria(query = currentQuery)
                val nextCriteria = if (isMaster) {
                    rawCriteria.copy(
                        screenerTab = GrowwScreenerTab.INTRADAY,
                        marketCapMin = MarketCapMinFilter.ALL,
                        selectedPresets = emptySet(),
                        selectedCaps = emptySet(),
                        selectedSectors = emptySet(),
                        selectedPriceRanges = emptySet(),
                        selectedRsiZones = emptySet(),
                        selectedMacdFilters = emptySet(),
                        selectedChanges = emptySet(),
                        selectedVolWeekAvgs = emptySet(),
                        selected52WHighs = emptySet(),
                        selected52WLows = emptySet(),
                        selectedTsRatings = emptySet(),
                        selectedFsRatings = emptySet()
                    )
                } else {
                    rawCriteria
                }
                filterFlow.value = nextCriteria
                val normalizedTarget = if (isMaster) {
                    target.copy(
                        screenerTab = GrowwScreenerTab.INTRADAY,
                        marketCapMin = MarketCapMinFilter.ALL,
                        selectedPresets = emptyList(),
                        selectedCaps = emptyList(),
                        selectedSectors = emptyList(),
                        selectedPriceRanges = emptyList(),
                        selectedRsiZones = emptyList(),
                        selectedMacdFilters = emptyList(),
                        selectedChanges = emptyList(),
                        basePoolMode = com.example.domain.model.ScreenerBasePool.FULL_UNIVERSE
                    )
                } else {
                    target
                }
                viewModelScope.launch(Dispatchers.IO) {
                    runCatching { prefsRepository.saveActiveScreenerSnapshot(normalizedTarget) }
                    syncScreenerToCloud(normalizedTarget, isBuiltIn = false)
                }
                syncMetaFlow.update {
                    it.copy(
                        actionFeedback = if (isMaster) {
                            "Reset \"${normalizedTarget.name}\" to defaults & synced"
                        } else if (saved != null) {
                            "Reset \"${normalizedTarget.name}\" to last saved config & synced"
                        } else {
                            "Reset \"${normalizedTarget.name}\" to defaults & synced"
                        }
                    )
                }
                return
            }
        }
        val activeTab = filterFlow.value.screenerTab
        val savedBuiltIn = latestBuiltInConfigs[activeTab]
        if (savedBuiltIn != null) {
            filterFlow.value = savedBuiltIn.toCriteria(query = currentQuery)
            viewModelScope.launch(Dispatchers.IO) {
                runCatching { prefsRepository.saveActiveScreenerSnapshot(savedBuiltIn) }
                syncScreenerToCloud(savedBuiltIn, isBuiltIn = true)
            }
            syncMetaFlow.update {
                it.copy(actionFeedback = "Reset \"${savedBuiltIn.name}\" to last saved config & synced")
            }
            return
        }
        filterFlow.update { current ->
            current.copy(
                conditionLogic = ConditionLogic.AND,
                conditionMatchMode = ConditionMatchMode.ALL,
                minMatchCount = 1,
                marketCapMin = MarketCapMinFilter.ABOVE_1000_CR,
                conditionConfig = defaultChartinkScreenerConditionConfig()
            )
        }
    }

    fun setScreenerBaseFilter(screenerId: String, useMasterQualityPool: Boolean) {
        if (com.example.domain.indicator.isMasterQualityScreenerId(screenerId)) return
        val nextMode = if (useMasterQualityPool) {
            com.example.domain.model.ScreenerBasePool.MASTER_QUALITY
        } else {
            com.example.domain.model.ScreenerBasePool.FULL_UNIVERSE
        }
        val builtInTab = ScreenerNewStockAlertTracker.builtInTabFromAlertId(screenerId)
        if (builtInTab != null) {
            val existing = latestBuiltInConfigs[builtInTab]
            val currentMode = com.example.domain.model.ScreenerBasePool.normalize(
                existing?.basePoolMode ?: com.example.domain.model.ScreenerBasePool.FULL_UNIVERSE
            )
            if (currentMode == nextMode && existing != null) return
            val baseCriteria = existing?.toCriteria() ?: defaultCriteriaForTab(builtInTab)
            val updated = (existing ?: baseCriteria.toSavedScreener(
                id = CloudSyncRepository.builtInDocId(builtInTab),
                name = builtInTab.label,
                createdAtMillis = System.currentTimeMillis()
            )).copy(
                sortOrder = (existing?.sortOrder ?: builtInTab.ordinal).coerceIn(0, 9998),
                isDeleted = false,
                basePoolMode = nextMode,
                alertEnabled = existing?.alertEnabled ?: (screenerId in latestScreenerAlertIds),
                updatedAtMillis = System.currentTimeMillis()
            )
            latestBuiltInConfigs = latestBuiltInConfigs + (builtInTab to updated)
            if (activeSavedIdFlow.value == null && filterFlow.value.screenerTab == builtInTab) {
                filterFlow.update { it.copy(basePoolMode = nextMode) }
            }
            viewModelScope.launch {
                try {
                    pendingBuiltInResets.remove(builtInTab)
                    pendingBuiltInDeletes.remove(builtInTab)
                    pendingBuiltInUpserts[builtInTab] = updated
                    prefsRepository.saveBuiltInScreenerConfig(builtInTab, updated)
                    syncScreenerToCloud(updated, isBuiltIn = true)
                    val label = if (useMasterQualityPool) {
                        "Base Pool: Master Quality (${qualitySummaryFlow.value.activeCount} active)"
                    } else {
                        "Base Pool: Full Universe"
                    }
                    syncMetaFlow.update { it.copy(actionFeedback = label) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w("ScreenerViewModel", "Failed to update built-in base pool: ${e.message}")
                }
            }
            return
        }
        val existing = latestSavedScreeners.firstOrNull { it.id == screenerId } ?: return
        if (com.example.domain.model.ScreenerBasePool.normalize(existing.basePoolMode) == nextMode) return
        val updated = existing.copy(
            basePoolMode = nextMode,
            updatedAtMillis = System.currentTimeMillis()
        )
        latestSavedScreeners = latestSavedScreeners.map { if (it.id == screenerId) updated else it }
        if (activeSavedIdFlow.value == screenerId) {
            filterFlow.update { it.copy(basePoolMode = nextMode) }
        }
        viewModelScope.launch {
            try {
                pendingSavedDeletes.remove(updated.id)
                pendingSavedUpserts[updated.id] = updated
                prefsRepository.saveScreener(updated)
                syncScreenerToCloud(updated, isBuiltIn = false)
                val label = if (useMasterQualityPool) {
                    "Base Pool: Master Quality (${qualitySummaryFlow.value.activeCount} active)"
                } else {
                    "Base Pool: Full Universe"
                }
                syncMetaFlow.update { it.copy(actionFeedback = label) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("ScreenerViewModel", "Failed to update screener base pool: ${e.message}")
            }
        }
    }

    private suspend fun loadFullUniverseWithPdfOverlay(): List<IntradayStock> {
        val rawFullUniverse = marketRepository.getFullUniverseSnapshot()
        if (rawFullUniverse.isEmpty()) return emptyList()
        val pdfMap = enrichmentRepository?.shareholdingPdfBySymbol?.value.orEmpty()
        return if (pdfMap.isEmpty()) {
            rawFullUniverse
        } else {
            rawFullUniverse.map { stock ->
                val metric = pdfMap[StockEnrichmentRepository.tickerKey(stock.metadata.symbol)]
                    ?: pdfMap[StockEnrichmentRepository.tickerKey(stock.metadata.ticker)]
                if (metric != null) stock.copy(shareholdingPdf = metric) else stock
            }
        }
    }

    fun runAndSaveMasterQualityList(forceRefresh: Boolean = true) {
        val repo = masterQualityRepository ?: return
        if (qualityRefreshingFlow.value) return
        viewModelScope.launch(Dispatchers.IO) {
            qualityRefreshingFlow.value = true
            try {
                // ALWAYS scan the FULL Room NSE universe — never latestStocksForQuality, activeSymbols, or search filters
                val stocks = loadFullUniverseWithPdfOverlay()
                val masterScreener = com.example.data.repository.MasterQualityRepository
                    .resolveMasterScreener(latestSavedScreeners)
                val result = if (forceRefresh) {
                    repo.runAndSaveQualityListWithResult(screener = masterScreener, stocks = stocks)
                } else {
                    repo.runDailyScanIfNeededWithResult(screener = masterScreener, stocks = stocks, forceRefresh = false)
                }
                when (result) {
                    is com.example.data.repository.MasterQualityScanResult.Saved -> {
                        val summary = result.summary
                        qualitySummaryFlow.value = summary
                        if (summary.activeCount > 1) {
                            syncMasterQualitySymbolsToCloud(summary.lastRefreshedDate, summary.lastEvaluatedAtMillis)
                        }
                        syncMetaFlow.update {
                            it.copy(
                                actionFeedback = "Saved Quality list: ${summary.activeCount} active, ${summary.removedCount} removed"
                            )
                        }
                    }
                    is com.example.data.repository.MasterQualityScanResult.Aborted -> {
                        syncMetaFlow.update {
                            it.copy(actionFeedback = result.userMessage)
                        }
                    }
                    com.example.data.repository.MasterQualityScanResult.SkippedUpToDate -> {
                        syncMetaFlow.update {
                            it.copy(actionFeedback = "Master Quality list already up to date for today")
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("ScreenerViewModel", "Failed to run Master Quality list: ${e.message}")
                syncMetaFlow.update { it.copy(actionFeedback = "Unable to run Master Quality scan right now") }
            } finally {
                qualityRefreshingFlow.value = false
            }
        }
    }

    private fun syncMasterQualitySymbolsToCloud(
        scanDateIst: String,
        updatedAtMillis: Long = System.currentTimeMillis()
    ) {
        val syncRepo = cloudSyncRepository ?: return
        val uid = currentUserId ?: return
        val repo = masterQualityRepository ?: return
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val activeSymbols = repo.getActiveSymbolsSet().sorted()
                if (activeSymbols.size <= 1) {
                    Log.w(
                        "ScreenerViewModel",
                        "Refusing to push collapsed Master Quality pool (${activeSymbols.size} symbols) to Firestore"
                    )
                    return@runCatching
                }
                syncRepo.syncMasterQualityPool(
                    userId = uid,
                    scanDateIst = scanDateIst,
                    activeSymbols = activeSymbols,
                    updatedAtMillis = updatedAtMillis.takeIf { it > 0L } ?: System.currentTimeMillis()
                )
            }.onFailure { err ->
                Log.w("ScreenerViewModel", "Lightweight Master Quality cloud sync skipped: ${err.message}")
            }
        }
    }

    fun clearAdvancedFilters() {
        val activeId = activeSavedIdFlow.value
        if (activeId != null && (
                com.example.domain.indicator.isMasterQualityScreenerId(activeId) ||
                    latestSavedScreeners.any { it.id == activeId }
                )
        ) {
            resetConditionConfig()
            return
        }
        filterFlow.update {
            it.copy(
                conditionLogic = ConditionLogic.AND,
                conditionMatchMode = ConditionMatchMode.ALL,
                minMatchCount = 1,
                marketCapMin = MarketCapMinFilter.ABOVE_1000_CR,
                selectedPresets = emptySet(),
                selectedCaps = emptySet(),
                selectedSectors = emptySet(),
                selectedPriceRanges = emptySet(),
                selectedRsiZones = emptySet(),
                selectedMacdFilters = emptySet(),
                selectedChanges = emptySet(),
                selectedVolWeekAvgs = emptySet(),
                selected52WHighs = emptySet(),
                selected52WLows = emptySet(),
                selectedTsRatings = emptySet(),
                selectedFsRatings = emptySet(),
                sortOption = defaultCriteriaForTab(it.screenerTab).sortOption,
                conditionConfig = ScreenerConditionConfig()
            )
        }
    }

    fun setActiveScreenerNewStockAlertsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            runCatching { prefsRepository.setActiveScreenerNewStockAlertsEnabled(enabled) }
            syncMetaFlow.update {
                it.copy(
                    actionFeedback = if (enabled) {
                        "New-stock alerts enabled for active screener"
                    } else {
                        "Active screener new-stock alerts paused"
                    }
                )
            }
        }
    }

    fun removeNewDetectedStock(symbol: String) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { prefsRepository.removeAlertHistoryEntry(symbol) }
            val syncRepo = cloudSyncRepository
            val uid = currentUserId
            if (syncRepo != null && uid != null) {
                runCatching { syncRepo.deleteAlertHistoryEntry(uid, symbol) }
            }
        }
    }

    fun clearNewDetectedStocks() {
        // Clear action is intentionally disabled/removed from UI to prevent accidental history wipes.
    }

    fun markNewStockAlertRead(alertId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val updated = runCatching { prefsRepository.markNewStockAlertRead(alertId) }.getOrNull()
            val syncRepo = cloudSyncRepository
            val uid = currentUserId
            if (syncRepo != null && uid != null && updated != null) {
                runCatching { syncRepo.markAlertHistoryRead(uid, updated) }
            }
        }
    }

    fun markAllNewStockAlertsRead() {
        viewModelScope.launch(Dispatchers.IO) {
            val markedItems = runCatching { prefsRepository.markAllNewStockAlertsRead() }
                .getOrDefault(emptyList())
            val syncRepo = cloudSyncRepository
            val uid = currentUserId
            if (syncRepo != null && uid != null && markedItems.isNotEmpty()) {
                runCatching { syncRepo.markAllAlertHistoryRead(uid, markedItems) }
            }
        }
    }

    fun clearNewStockAlertHistory() {
        // Clear action is intentionally disabled/removed from UI to prevent accidental history wipes.
    }

    fun toggleWatchlist(symbol: String) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val currentWatchlist = prefsRepository.watchlistSymbols.first()
                val nextPinned = symbol !in currentWatchlist
                if (nextPinned) {
                    synchronized(pendingWatchlistRemoves) { pendingWatchlistRemoves.remove(symbol) }
                    synchronized(pendingWatchlistAdds) { pendingWatchlistAdds.add(symbol) }
                } else {
                    synchronized(pendingWatchlistAdds) { pendingWatchlistAdds.remove(symbol) }
                    synchronized(pendingWatchlistRemoves) { pendingWatchlistRemoves.add(symbol) }
                }
                latestWatchlistSymbols = if (nextPinned) currentWatchlist + symbol else currentWatchlist - symbol
                prefsRepository.toggleWatchlist(symbol)
                val syncRepo = cloudSyncRepository
                val uid = currentUserId
                if (syncRepo != null && uid != null) {
                    try {
                        syncRepo.setWatchlistSymbol(uid, symbol, nextPinned)
                        synchronized(pendingWatchlistAdds) { pendingWatchlistAdds.remove(symbol) }
                        synchronized(pendingWatchlistRemoves) { pendingWatchlistRemoves.remove(symbol) }
                        syncMetaFlow.update { it.copy(isCloudSynced = true, cloudSyncError = null) }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        syncMetaFlow.update {
                            it.copy(
                                isCloudSynced = false,
                                cloudSyncError = CloudSyncRepository.formatCloudSyncError(
                                    "users/$uid/watchlist",
                                    e
                                )
                            )
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("ScreenerViewModel", "Failed to toggle watchlist: ${e.message}", e)
            }
        }
    }

    private fun createMinimalDetectedAtlasStock(
        symbol: String,
        ticker: String,
        detectedAtMillis: Long
    ): IntradayStock {
        val fm = FundamentalMetrics(
            qoqGrowthPct = 0.0,
            qoqYoyGrowthPct = 0.0,
            ttmGrowthPct = 0.0,
            yoyGrowthPct = 0.0,
            peRatio = 0.0,
            roePct = 0.0
        )
        return IntradayStock(
            metadata = StockMetadata(
                symbol = symbol,
                ticker = ticker,
                companyName = ticker,
                sector = "NSE",
                marketCapCategory = MarketCapCategory.MID,
                marketCapCr = 0L,
                fundamentals = fm,
                exchange = "NSE"
            ),
            lastPrice = 0.0,
            previousClose = 0.0,
            openPrice = 0.0,
            dayHigh = 0.0,
            dayLow = 0.0,
            week52High = 0.0,
            week52Low = 0.0,
            volume = 0L,
            weekAvgVolume = 0L,
            volumeVsWeekAvgPercent = 0.0,
            downFrom52WHighPercent = 0.0,
            upFrom52WLowPercent = 0.0,
            change = 0.0,
            changePercent = 0.0,
            candles = emptyList(),
            technicals = TechnicalSummary(
                rsi14 = 50.0,
                macdLine = 0.0,
                macdSignal = 0.0,
                macdHistogram = 0.0,
                isMacdBullish = false,
                vwap = 0.0,
                vwapSeries = emptyList(),
                ema20Series = emptyList(),
                ema50Series = emptyList(),
                volumeRatio = 1.0,
                pivots = TechnicalIndicators.computePivots(0.0, 0.0, 0.0),
                primarySignal = IntradaySignal.CONSOLIDATING,
                technicalScore = 0,
                technicalRating = ScoreRating.NEUTRAL
            ),
            fundamentalSummary = FundamentalSummary(
                metrics = fm,
                fundamentalScore = 0,
                fundamentalRating = ScoreRating.NEUTRAL
            ),
            lastUpdatedMillis = detectedAtMillis,
            isFromCache = false
        )
    }

    fun recordSearchQuery(query: String) {
        val clean = query.trim()
        if (clean.length < 2) return
        viewModelScope.launch {
            searchHistoryRepository?.recordQuery(clean)
            if (!syncMetaFlow.value.isOffline) {
                runCatching {
                    withTimeoutOrNull(5_500L) {
                        marketRepository.searchAndResolveStocks(
                            rawQuery = clean,
                            timeframe = filterFlow.value.timeframe
                        )
                    }
                }.onFailure { err ->
                    if (err is CancellationException) throw err
                }
            }
        }
    }

    fun recordStockSelection(symbol: String) {
        val stock = uiState.value.allStocks.firstOrNull {
            it.metadata.symbol.equals(symbol, ignoreCase = true)
        }
        val activeQuery = filterFlow.value.query.trim()
        viewModelScope.launch {
            if (activeQuery.length >= 2) {
                searchHistoryRepository?.recordQuery(activeQuery)
            }
            if (stock != null) {
                searchHistoryRepository?.recordStockSelection(
                    symbol = stock.metadata.symbol,
                    ticker = stock.metadata.ticker,
                    companyName = stock.metadata.companyName
                )
            } else if (symbol.isNotBlank()) {
                searchHistoryRepository?.recordStockSelection(
                    symbol = symbol,
                    ticker = symbol.substringBefore('.'),
                    companyName = ""
                )
            }
        }
    }

    fun applyRecentSearch(entry: RecentSearchEntity, onNavigateToStock: (String) -> Unit) {
        when (entry.resolvedType()) {
            SearchHistoryEntryType.STOCK -> {
                val targetSymbol = entry.targetId?.takeIf { it.isNotBlank() }
                if (targetSymbol != null) {
                    recordStockSelection(targetSymbol)
                    onNavigateToStock(targetSymbol)
                } else {
                    updateQuery(entry.queryText)
                    recordSearchQuery(entry.queryText)
                }
            }
            SearchHistoryEntryType.SCREENER -> {
                val target = entry.targetId.orEmpty()
                when {
                    target.startsWith("custom:") -> {
                        val id = target.removePrefix("custom:")
                        val saved = latestSavedScreeners.firstOrNull { it.id == id }
                        if (saved != null) {
                            applySavedScreener(saved)
                        } else {
                            updateQuery(entry.queryText)
                        }
                    }
                    target.startsWith("tab:") -> {
                        val tabName = target.removePrefix("tab:")
                        val tab = GrowwScreenerTab.entries.firstOrNull { it.name == tabName }
                        if (tab != null) {
                            selectScreenerTab(tab)
                        } else {
                            updateQuery(entry.queryText)
                        }
                    }
                    else -> {
                        updateQuery(entry.queryText)
                    }
                }
            }
            SearchHistoryEntryType.QUERY -> {
                updateQuery(entry.queryText)
                recordSearchQuery(entry.queryText)
            }
        }
    }

    fun deleteRecentSearch(normalizedKey: String) {
        viewModelScope.launch {
            searchHistoryRepository?.deleteEntry(normalizedKey)
        }
    }

    fun clearRecentSearches() {
        viewModelScope.launch {
            searchHistoryRepository?.clearAll()
        }
    }

    /**
     * Immediately promotes & fetches 0-delay batched live quotes for the given symbols
     * (used when opening Notification History, Notification Watchlist, or Watchlist so live prices
     * refresh in ~150–300ms instead of waiting for Slow Lane scans).
     */
    fun refreshPrioritySymbols(
        symbols: Collection<String>,
        forceRefresh: Boolean = true
    ) {
        val clean = symbols.asSequence()
            .map { it.trim().uppercase(Locale.US) }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(40)
            .toSet()
        if (clean.isEmpty() || syncMetaFlow.value.isOffline) return
        marketRepository.promoteToFastLane(clean)
        if (quoteHub != null) {
            quoteHub.triggerImmediatePoll(extraSymbols = clean, forceRefresh = forceRefresh)
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                marketRepository.pollFastLaneQuotes(
                    visibleSymbols = clean,
                    timeframe = filterFlow.value.timeframe,
                    forceRefresh = forceRefresh
                )
            }.onFailure { err ->
                if (err is CancellationException) throw err
                Log.w("ScreenerViewModel", "Priority symbol fast refresh error: ${err.message}")
            }
        }
    }

    private fun buildFastLaneVisibleSymbols(extraVisible: Collection<String> = emptyList()): Set<String> {
        val fast = LinkedHashSet<String>(64)
        marketRepository.getActiveOpenChartSymbol()?.let { fast.add(it) }
        marketRepository.getPromotedFastLaneSymbols(limit = 16).forEach { fast.add(it) }
        latestPortfolioSymbols.forEach { fast.add(it) }
        latestWatchlistSymbols.forEach { fast.add(it) }
        latestAlertSymbols.forEach { fast.add(it) }
        latestNewStocksWatchlistSymbols.asSequence().take(18).forEach { fast.add(it) }
        latestNotificationHistorySymbols.asSequence().take(12).forEach { fast.add(it) }
        extraVisible.asSequence().take(FAST_LANE_VISIBLE_SCREENER_LIMIT).forEach { fast.add(it) }
        latestVisibleScreenerSymbols.asSequence().take(FAST_LANE_VISIBLE_SCREENER_LIMIT).forEach { fast.add(it) }
        AtlasLiveAlertStore.state.value.symbolsInOrder.asSequence().take(10).forEach { raw ->
            val sym = raw.trim().uppercase(Locale.US)
            if (sym.isNotEmpty()) {
                fast.add(if (sym.contains('.')) sym else "$sym.NS")
            }
        }
        return fast
    }

    private fun <T> Set<T>.toggle(item: T): Set<T> {
        return if (item in this) this - item else this + item
    }

    class Factory(
        private val marketRepository: MarketRepository,
        private val prefsRepository: UserPreferencesRepository,
        private val cloudSyncRepository: CloudSyncRepository? = null,
        private val currentUserId: String? = null,
        private val marketDataCacheStore: MarketDataCacheStore? = null,
        private val searchHistoryRepository: SearchHistoryRepository? = null,
        private val enrichmentRepository: StockEnrichmentRepository? = null,
        private val quoteHub: QuoteHub? = null,
        private val masterQualityRepository: com.example.data.repository.MasterQualityRepository? = null
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return ScreenerViewModel(
                marketRepository = marketRepository,
                prefsRepository = prefsRepository,
                cloudSyncRepository = cloudSyncRepository,
                currentUserId = currentUserId,
                marketDataCacheStore = marketDataCacheStore,
                searchHistoryRepository = searchHistoryRepository,
                enrichmentRepository = enrichmentRepository,
                quoteHub = quoteHub,
                masterQualityRepository = masterQualityRepository
            ) as T
        }
    }

    companion object {
        private const val SLOW_LANE_POLL_INTERVAL_MS = 60_000L
        private const val SLOW_LANE_ARMED_INTERVAL_MS = 60_000L
        private const val FAST_LANE_VISIBLE_SCREENER_LIMIT = 25
    }
}
