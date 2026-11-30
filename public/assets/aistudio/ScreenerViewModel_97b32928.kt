package com.example.ui.viewmodel

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.CachedScreenerResultEntity
import com.example.data.local.UserPreferencesRepository
import com.example.data.remote.OperationType
import com.example.data.remote.handleFirestoreError
import com.example.data.remote.unwrapFirestoreError
import com.example.data.repository.CloudSyncRepository
import com.example.data.repository.MarketRepository
import com.example.data.repository.MarketSyncResult
import com.example.domain.indicator.ScreenerCriteria
import com.example.domain.indicator.ScreenerEvaluator
import com.example.domain.indicator.defaultCriteriaForTab
import com.example.domain.indicator.toCriteria
import com.example.domain.model.ChangePercentFilter
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.ConditionLogic
import com.example.domain.model.ConditionMatchMode
import com.example.domain.model.GrowwScreenerTab
import com.example.domain.model.IntradayStock
import com.example.domain.model.MacdSignalFilter
import com.example.domain.model.MarketCapCategory
import com.example.domain.model.MarketCapMinFilter
import com.example.domain.model.MarketIndex
import com.example.domain.model.PriceRangeFilter
import com.example.domain.model.RsiZone
import com.example.domain.model.SavedScreener
import com.example.domain.model.ScoreRating
import com.example.domain.model.ScreenerConditionConfig
import com.example.domain.model.ScreenerPreset
import com.example.domain.model.ScreenerViewMode
import com.example.domain.model.SortOption
import com.example.domain.model.VolumeWeekAvgFilter
import com.example.domain.model.Week52HighFilter
import com.example.domain.model.Week52LowFilter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class ScreenerUiState(
    val isLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    val isLiveFeed: Boolean = false,
    val isOffline: Boolean = false,
    val isAutoLiveEnabled: Boolean = true,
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
    val viewMode: ScreenerViewMode = ScreenerViewMode.CARDS,
    val savedScreeners: List<SavedScreener> = emptyList(),
    val builtInConfigs: Map<GrowwScreenerTab, SavedScreener> = emptyMap(),
    val activeSavedScreenerId: String? = null,
    val hasUnsavedChanges: Boolean = false,
    val isCloudSynced: Boolean = false,
    val cloudSyncError: String? = null
) {
    val activeCustomScreener: SavedScreener?
        get() = activeSavedScreenerId?.let { id -> savedScreeners.firstOrNull { it.id == id } }

    val activeScreenerName: String
        get() = activeCustomScreener?.name ?: filters.screenerTab.label
}

private data class SyncMeta(
    val isRefreshing: Boolean = false,
    val isLiveFeed: Boolean = false,
    val isOffline: Boolean = false,
    val statusMessage: String? = null,
    val hasCompletedInitialSync: Boolean = false,
    val isAutoLiveEnabled: Boolean = true,
    val actionFeedback: String? = null,
    val isCloudSynced: Boolean = false,
    val cloudSyncError: String? = null
)

class ScreenerViewModel(
    private val marketRepository: MarketRepository,
    private val prefsRepository: UserPreferencesRepository,
    private val cloudSyncRepository: CloudSyncRepository? = null,
    private val currentUserId: String? = null
) : ViewModel() {

    private val filterFlow = MutableStateFlow(ScreenerCriteria())
    private val syncMetaFlow = MutableStateFlow(SyncMeta())
    private val viewModeFlow = MutableStateFlow(ScreenerViewMode.CARDS)
    private val activeSavedIdFlow = MutableStateFlow<String?>(null)
    private var cloudSyncJob: Job? = null
    private var latestSavedScreeners: List<SavedScreener> = emptyList()
    private var latestBuiltInConfigs: Map<GrowwScreenerTab, SavedScreener> = emptyMap()
    private var latestWatchlistSymbols: Set<String> = emptySet()

    private val offlineCacheBundleFlow = combine(
        marketRepository.observeCachedWatchlistStocks(),
        marketRepository.observeLatestCachedScreenerResult()
    ) { cachedWatchlist, cachedScreener ->
        cachedWatchlist to cachedScreener
    }

    private val marketAndPrefsFlow = combine(
        marketRepository.observeIndices(),
        marketRepository.observeStocks(),
        prefsRepository.watchlistSymbols,
        prefsRepository.savedScreeners,
        prefsRepository.builtInScreenerConfigs
    ) { indices, stocks, watchlist, savedScreeners, builtInConfigs ->
        latestWatchlistSymbols = watchlist
        latestSavedScreeners = savedScreeners
        latestBuiltInConfigs = builtInConfigs
        BaseMarketBundle(indices, stocks, watchlist, savedScreeners, builtInConfigs)
    }.combine(offlineCacheBundleFlow) { bundle, cachePair ->
        bundle.copy(
            cachedWatchlist = cachePair.first,
            cachedScreener = cachePair.second
        )
    }

    private data class BaseMarketBundle(
        val indices: List<MarketIndex>,
        val stocks: List<IntradayStock>,
        val watchlist: Set<String>,
        val savedScreeners: List<SavedScreener>,
        val builtInConfigs: Map<GrowwScreenerTab, SavedScreener>,
        val cachedWatchlist: List<IntradayStock> = emptyList(),
        val cachedScreener: CachedScreenerResultEntity? = null
    )

    val uiState: StateFlow<ScreenerUiState> = combine(
        marketAndPrefsFlow,
        filterFlow,
        syncMetaFlow,
        viewModeFlow,
        activeSavedIdFlow
    ) { bundle, filters, syncMeta, viewMode, activeSavedId ->
        val filtered = ScreenerEvaluator.filterAndSort(bundle.stocks, filters)
        val livePinned = bundle.stocks.filter { it.metadata.symbol in bundle.watchlist }
        val livePinnedSymbols = livePinned.mapTo(HashSet()) { it.metadata.symbol }
        val offlineFallbackPinned = bundle.cachedWatchlist.filter {
            it.metadata.symbol in bundle.watchlist && it.metadata.symbol !in livePinnedSymbols
        }
        val pinned = (livePinned + offlineFallbackPinned).distinctBy { it.metadata.symbol }

        val latestUpdate = bundle.stocks.maxOfOrNull { it.lastUpdatedMillis }
            ?: bundle.cachedScreener?.syncedAtMillis
            ?: bundle.cachedWatchlist.maxOfOrNull { it.lastUpdatedMillis }
            ?: 0L
        val stillLoading = bundle.stocks.isEmpty() && !syncMeta.hasCompletedInitialSync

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
        for (i in bundle.stocks.indices) {
            val sec = bundle.stocks[i].metadata.sector
            if (sec.isNotBlank()) sectorSet.add(sec)
        }
        val sectors = sectorSet.sorted()

        ScreenerUiState(
            isLoading = stillLoading,
            isRefreshing = syncMeta.isRefreshing,
            isLiveFeed = syncMeta.isLiveFeed,
            isOffline = syncMeta.isOffline,
            isAutoLiveEnabled = syncMeta.isAutoLiveEnabled,
            statusMessage = syncMeta.statusMessage,
            actionFeedback = syncMeta.actionFeedback,
            lastSyncedMillis = latestUpdate,
            cachedScreenerSyncedMillis = bundle.cachedScreener?.syncedAtMillis ?: 0L,
            cachedScreenerSummary = bundle.cachedScreener?.let {
                "${it.screenerTitle}: ${it.totalMatchedCount} matched (${it.filterSummary})"
            },
            indices = bundle.indices,
            allStocks = bundle.stocks,
            filteredStocks = filtered,
            availableSectors = sectors,
            watchlistStocks = pinned,
            watchlistSymbols = bundle.watchlist,
            filters = filters,
            viewMode = viewMode,
            savedScreeners = bundle.savedScreeners,
            builtInConfigs = bundle.builtInConfigs,
            activeSavedScreenerId = activeSavedId,
            hasUnsavedChanges = isModified,
            isCloudSynced = syncMeta.isCloudSynced,
            cloudSyncError = syncMeta.cloudSyncError
        )
    }.flowOn(Dispatchers.Default)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = ScreenerUiState()
        )

    init {
        viewModelScope.launch {
            val savedBuiltIns = prefsRepository.builtInScreenerConfigs.first()
            latestBuiltInConfigs = savedBuiltIns
            latestSavedScreeners = prefsRepository.savedScreeners.first()
            latestWatchlistSymbols = prefsRepository.watchlistSymbols.first()
            savedBuiltIns[GrowwScreenerTab.INTRADAY]?.let { config ->
                filterFlow.value = config.toCriteria()
            }
            refreshMarket(timeframe = filterFlow.value.timeframe, silent = false)
        }

        if (cloudSyncRepository != null && currentUserId != null) {
            startRealtimeCloudSync(cloudSyncRepository, currentUserId)
        }

        // Real-time live polling loop every 15 seconds using fast incremental quote updates
        viewModelScope.launch {
            while (isActive) {
                delay(15_000L)
                if (syncMetaFlow.value.isAutoLiveEnabled && !syncMetaFlow.value.isRefreshing) {
                    refreshMarket(
                        timeframe = filterFlow.value.timeframe,
                        silent = true,
                        liveQuoteOnly = true
                    )
                }
            }
        }

        // On-demand multi-timeframe OHLC candle hydration for Cash-segment Price Indicators
        @OptIn(ExperimentalCoroutinesApi::class)
        viewModelScope.launch {
            filterFlow
                .map { f ->
                    val cfg = f.conditionConfig
                    val activePriceIndRules = cfg.priceIndicatorRules.filter { it.enabled }
                    val activeVolumeRules = cfg.volumeRules.filter { it.enabled }
                    val activePriceMaRules = cfg.priceVsMaRules.filter { it.enabled }
                    val needsIntraday =
                        (cfg.priceIndicatorsEnabled && activePriceIndRules.any {
                            it.left.timeframe.isIntraday || it.right.timeframe.isIntraday
                        }) ||
                        (cfg.volumeEnabled && activeVolumeRules.any { it.timeframe.isIntraday }) ||
                        (cfg.priceVsMaEnabled && activePriceMaRules.any { it.timeframe.isIntraday })
                    val needsDailyOrHigher =
                        (cfg.priceIndicatorsEnabled && activePriceIndRules.any {
                            !it.left.timeframe.isIntraday || !it.right.timeframe.isIntraday
                        }) ||
                        (cfg.volumeEnabled && activeVolumeRules.any { !it.timeframe.isIntraday }) ||
                        (cfg.priceVsMaEnabled && activePriceMaRules.any { !it.timeframe.isIntraday })
                    val anyOhlcRuleEnabled =
                        cfg.priceIndicatorsEnabled || cfg.volumeEnabled || cfg.priceVsMaEnabled
                    PriceHydrationSpec(
                        enabled = anyOhlcRuleEnabled,
                        needsIntraday = needsIntraday,
                        needsDailyOrHigher = needsDailyOrHigher,
                        tab = f.screenerTab,
                        marketCapMin = if (cfg.overallMatchMode == ConditionMatchMode.ALL && cfg.marketCapEnabled) {
                            cfg.marketCapMin
                        } else {
                            MarketCapMinFilter.ALL
                        }
                    )
                }
                .distinctUntilChanged()
                .flatMapLatest { spec ->
                    if (!spec.enabled || (!spec.needsIntraday && !spec.needsDailyOrHigher)) {
                        flowOf(null)
                    } else {
                        marketRepository.observeStocks()
                            .map { stocks ->
                                val candidates = stocks.asSequence()
                                    .filter { stock ->
                                        val meta = stock.metadata
                                        val tabOk = when (spec.tab) {
                                            GrowwScreenerTab.INTRADAY -> true
                                            GrowwScreenerTab.MOST_BOUGHT -> meta.isGrowwMostBought
                                            GrowwScreenerTab.MTF_MOST_TRADED -> meta.mtfLeverage != null
                                            GrowwScreenerTab.VOLUME_SHOCKERS -> true
                                        }
                                        val mcapOk = spec.marketCapMin == MarketCapMinFilter.ALL ||
                                            meta.marketCapCr > spec.marketCapMin.minCrores
                                        tabOk && mcapOk
                                    }
                                    .map { it.metadata.symbol }
                                    .take(80)
                                    .toList()
                                spec to candidates
                            }
                            .distinctUntilChanged()
                    }
                }
                .collectLatest { payload ->
                    val (spec, candidates) = payload ?: return@collectLatest
                    if (candidates.isEmpty()) return@collectLatest
                    delay(250L)
                    runCatching {
                        marketRepository.hydratePriceIndicatorCandles(
                            symbols = candidates,
                            needsIntraday = spec.needsIntraday,
                            needsDailyOrHigher = spec.needsDailyOrHigher
                        )
                    }.onFailure { err ->
                        if (err is CancellationException) throw err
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
    }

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
        val tab: GrowwScreenerTab,
        val marketCapMin: MarketCapMinFilter
    )

    fun retryCloudSync() {
        val syncRepo = cloudSyncRepository
        val uid = currentUserId
        if (syncRepo == null || uid == null) {
            syncMetaFlow.update {
                it.copy(
                    isCloudSynced = false,
                    cloudSyncError = "Sign in with Google to enable cloud sync."
                )
            }
            return
        }
        syncMetaFlow.update { it.copy(cloudSyncError = null) }
        startRealtimeCloudSync(syncRepo, uid)
    }

    private fun startRealtimeCloudSync(syncRepo: CloudSyncRepository, userId: String) {
        cloudSyncJob?.cancel()
        cloudSyncJob = viewModelScope.launch {
            try {
                val localWatchlist = prefsRepository.watchlistSymbols.first()
                val localSaved = prefsRepository.savedScreeners.first()
                val localBuiltIns = prefsRepository.builtInScreenerConfigs.first()
                syncRepo.seedFromLocalIfNeeded(
                    userId = userId,
                    localWatchlist = localWatchlist,
                    localSaved = localSaved,
                    localBuiltIns = localBuiltIns
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val root = unwrapFirestoreError(e) ?: e
                syncMetaFlow.update {
                    it.copy(cloudSyncError = root.localizedMessage ?: "Cloud sync setup failed")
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
                                cloudSyncError = root.localizedMessage ?: "Watchlist sync paused"
                            )
                        }
                    }
                    .collect { cloudSymbols ->
                        if (cloudSymbols != latestWatchlistSymbols) {
                            latestWatchlistSymbols = cloudSymbols
                            prefsRepository.replaceWatchlistFromCloud(cloudSymbols)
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
                        handleFirestoreError(root, OperationType.LIST, "users/$userId/screeners")
                        Log.w("ScreenerVM", "Screener cloud sync error", root)
                        syncMetaFlow.update {
                            it.copy(
                                isCloudSynced = false,
                                cloudSyncError = root.localizedMessage ?: "Screener sync paused"
                            )
                        }
                    }
                    .collect { bundle ->
                        val currentFilters = filterFlow.value
                        val activeId = activeSavedIdFlow.value
                        val prevBaseline = if (activeId != null) {
                            latestSavedScreeners.firstOrNull { it.id == activeId }
                                ?.toCriteria(query = currentFilters.query)
                        } else {
                            latestBuiltInConfigs[currentFilters.screenerTab]
                                ?.toCriteria(query = currentFilters.query)
                                ?: defaultCriteriaForTab(currentFilters.screenerTab, query = currentFilters.query)
                        }
                        val wasDirty = prevBaseline != null && currentFilters != prevBaseline

                        val cleanedSaved = bundle.savedScreeners.map { it.sanitizedForUi() }
                        val cleanedBuiltIns = bundle.builtInConfigs.mapValues { (_, v) -> v.sanitizedForUi() }
                        latestSavedScreeners = cleanedSaved
                        latestBuiltInConfigs = cleanedBuiltIns
                        prefsRepository.replaceScreenersFromCloud(cleanedSaved, cleanedBuiltIns)

                        if (!wasDirty) {
                            if (activeId != null) {
                                val updatedCustom = cleanedSaved.firstOrNull { it.id == activeId }
                                if (updatedCustom != null) {
                                    val nextCriteria = updatedCustom.toCriteria(query = currentFilters.query)
                                    if (nextCriteria != currentFilters) {
                                        filterFlow.value = nextCriteria
                                    }
                                } else {
                                    activeSavedIdFlow.value = null
                                    val tab = GrowwScreenerTab.INTRADAY
                                    filterFlow.value = cleanedBuiltIns[tab]
                                        ?.toCriteria(query = currentFilters.query)
                                        ?: defaultCriteriaForTab(tab, query = currentFilters.query)
                                }
                            } else {
                                val tab = currentFilters.screenerTab
                                val nextCriteria = cleanedBuiltIns[tab]
                                    ?.toCriteria(query = currentFilters.query)
                                    ?: defaultCriteriaForTab(tab, query = currentFilters.query)
                                if (nextCriteria != currentFilters) {
                                    filterFlow.value = nextCriteria
                                }
                            }
                        }

                        syncMetaFlow.update { it.copy(isCloudSynced = true, cloudSyncError = null) }
                    }
            }
        }
    }

    fun toggleAutoLive() {
        val next = !syncMetaFlow.value.isAutoLiveEnabled
        syncMetaFlow.update { it.copy(isAutoLiveEnabled = next) }
        if (next) {
            refreshMarket(timeframe = filterFlow.value.timeframe, silent = true)
        }
    }

    fun clearActionFeedback() {
        syncMetaFlow.update { it.copy(actionFeedback = null) }
    }

    fun refreshMarket(
        timeframe: ChartTimeframe = filterFlow.value.timeframe,
        silent: Boolean = false,
        liveQuoteOnly: Boolean = false
    ) {
        if (syncMetaFlow.value.isRefreshing) return
        viewModelScope.launch {
            syncMetaFlow.update {
                it.copy(
                    isRefreshing = !silent,
                    statusMessage = if (silent) it.statusMessage else null
                )
            }
            when (val result = marketRepository.refreshMarket(timeframe, liveQuoteOnly = liveQuoteOnly)) {
                is MarketSyncResult.LiveSuccess -> {
                    syncMetaFlow.update {
                        it.copy(
                            isRefreshing = false,
                            isLiveFeed = true,
                            isOffline = false,
                            statusMessage = null,
                            hasCompletedInitialSync = true
                        )
                    }
                }
                is MarketSyncResult.PartialOrCached -> {
                    syncMetaFlow.update {
                        it.copy(
                            isRefreshing = false,
                            isLiveFeed = true,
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
        }
    }

    fun selectScreenerTab(tab: GrowwScreenerTab) {
        val prevTimeframe = filterFlow.value.timeframe
        val currentQuery = filterFlow.value.query
        activeSavedIdFlow.value = null
        val savedConfig = latestBuiltInConfigs[tab]
        val nextCriteria = savedConfig?.toCriteria(query = currentQuery)
            ?: defaultCriteriaForTab(tab, query = currentQuery)
        filterFlow.value = nextCriteria
        if (nextCriteria.timeframe != prevTimeframe) {
            refreshMarket(nextCriteria.timeframe, silent = false)
        }
    }

    fun applySavedScreener(saved: SavedScreener) {
        val prevTimeframe = filterFlow.value.timeframe
        val currentQuery = filterFlow.value.query
        filterFlow.value = saved.toCriteria(query = currentQuery)
        activeSavedIdFlow.value = saved.id
        if (saved.timeframe != prevTimeframe) {
            refreshMarket(saved.timeframe, silent = false)
        }
    }

    fun saveActiveScreener(customName: String? = null) {
        val current = filterFlow.value
        val activeId = activeSavedIdFlow.value
        val now = System.currentTimeMillis()
        viewModelScope.launch {
            if (activeId != null) {
                val existing = latestSavedScreeners.firstOrNull { it.id == activeId }
                val finalName = customName?.trim()?.takeIf { it.isNotEmpty() }
                    ?: existing?.name
                    ?: current.defaultSaveName()
                val updated = current.toSavedScreener(
                    id = activeId,
                    name = finalName,
                    createdAtMillis = existing?.createdAtMillis ?: now
                )
                prefsRepository.saveScreener(updated)
                syncScreenerToCloud(updated, isBuiltIn = false)
                syncMetaFlow.update { it.copy(actionFeedback = "Saved \"$finalName\"") }
            } else {
                val tab = current.screenerTab
                val existing = latestBuiltInConfigs[tab]
                val config = current.toSavedScreener(
                    id = CloudSyncRepository.builtInDocId(tab),
                    name = tab.label,
                    createdAtMillis = existing?.createdAtMillis ?: now
                )
                prefsRepository.saveBuiltInScreenerConfig(tab, config)
                syncScreenerToCloud(config, isBuiltIn = true)
                syncMetaFlow.update { it.copy(actionFeedback = "Saved \"${tab.label}\" settings") }
            }
        }
    }

    fun saveAsNewScreener(name: String) {
        val cleanName = name.trim().ifEmpty { filterFlow.value.defaultSaveName() }
        val now = System.currentTimeMillis()
        val id = "scr_$now"
        val saved = filterFlow.value.toSavedScreener(
            id = id,
            name = cleanName,
            createdAtMillis = now
        )
        viewModelScope.launch {
            prefsRepository.saveScreener(saved)
            activeSavedIdFlow.value = id
            syncScreenerToCloud(saved, isBuiltIn = false)
            syncMetaFlow.update { it.copy(actionFeedback = "Created \"$cleanName\"") }
        }
    }

    fun deleteSavedScreener(id: String) {
        val deletedName = latestSavedScreeners.firstOrNull { it.id == id }?.name
        if (activeSavedIdFlow.value == id) {
            selectScreenerTab(GrowwScreenerTab.INTRADAY)
        }
        viewModelScope.launch {
            prefsRepository.deleteSavedScreener(id)
            deleteScreenerFromCloud(id)
            if (deletedName != null) {
                syncMetaFlow.update { it.copy(actionFeedback = "Deleted \"$deletedName\"") }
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
                prefsRepository.resetBuiltInScreenerConfig(tab)
                deleteBuiltInFromCloud(tab)
            }
            val prevTf = filterFlow.value.timeframe
            val reset = defaultCriteriaForTab(tab, query = currentQuery)
            filterFlow.value = reset
            if (reset.timeframe != prevTf) {
                refreshMarket(reset.timeframe, silent = false)
            }
        }
    }

    private suspend fun syncScreenerToCloud(screener: SavedScreener, isBuiltIn: Boolean) {
        val syncRepo = cloudSyncRepository ?: return
        val uid = currentUserId ?: return
        try {
            syncRepo.saveScreener(uid, screener, isBuiltIn = isBuiltIn)
            syncMetaFlow.update { it.copy(isCloudSynced = true, cloudSyncError = null) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val root = unwrapFirestoreError(e) ?: e
            syncMetaFlow.update {
                it.copy(cloudSyncError = root.localizedMessage ?: "Failed to sync screener")
            }
        }
    }

    private suspend fun deleteScreenerFromCloud(screenerId: String) {
        val syncRepo = cloudSyncRepository ?: return
        val uid = currentUserId ?: return
        try {
            syncRepo.deleteScreener(uid, screenerId)
            syncMetaFlow.update { it.copy(isCloudSynced = true, cloudSyncError = null) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val root = unwrapFirestoreError(e) ?: e
            syncMetaFlow.update {
                it.copy(cloudSyncError = root.localizedMessage ?: "Failed to remove screener from cloud")
            }
        }
    }

    private suspend fun deleteBuiltInFromCloud(tab: GrowwScreenerTab) {
        val syncRepo = cloudSyncRepository ?: return
        val uid = currentUserId ?: return
        try {
            syncRepo.deleteBuiltInScreener(uid, tab)
            syncMetaFlow.update { it.copy(isCloudSynced = true, cloudSyncError = null) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val root = unwrapFirestoreError(e) ?: e
            syncMetaFlow.update {
                it.copy(cloudSyncError = root.localizedMessage ?: "Failed to reset screener in cloud")
            }
        }
    }

    fun selectTimeframe(timeframe: ChartTimeframe) {
        if (filterFlow.value.timeframe == timeframe) return
        filterFlow.update { it.copy(timeframe = timeframe) }
        refreshMarket(timeframe, silent = false)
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
            it.copy(
                marketCapMin = filter,
                conditionConfig = it.conditionConfig.copy(marketCapMin = filter)
            )
        }
    }

    fun toggleMin1000Cr() {
        filterFlow.update {
            val next = if (it.marketCapMin == MarketCapMinFilter.ABOVE_1000_CR) {
                MarketCapMinFilter.ALL
            } else {
                MarketCapMinFilter.ABOVE_1000_CR
            }
            it.copy(
                marketCapMin = next,
                conditionConfig = it.conditionConfig.copy(marketCapMin = next)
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
        filterFlow.update { current ->
            val updated = transform(current.conditionConfig)
                .withoutRemovedConditions()
                .copy(isCustomized = true)
            val nextLogic = if (updated.overallMatchMode == ConditionMatchMode.ALL) {
                ConditionLogic.AND
            } else {
                ConditionLogic.OR
            }
            current.copy(
                conditionLogic = nextLogic,
                conditionMatchMode = updated.overallMatchMode,
                minMatchCount = updated.overallMinMatchCount,
                marketCapMin = updated.marketCapMin,
                conditionConfig = updated
            )
        }
    }

    private fun SavedScreener.sanitizedForUi(): SavedScreener = copy(
        marketCapMin = if (marketCapMin == MarketCapMinFilter.ALL) {
            MarketCapMinFilter.ALL
        } else {
            MarketCapMinFilter.ABOVE_1000_CR
        },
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
        filterFlow.update { current ->
            current.copy(
                conditionLogic = ConditionLogic.AND,
                conditionMatchMode = ConditionMatchMode.ALL,
                minMatchCount = 1,
                marketCapMin = MarketCapMinFilter.ABOVE_1000_CR,
                conditionConfig = ScreenerConditionConfig()
            )
        }
    }

    fun clearAdvancedFilters() {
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

    fun toggleWatchlist(symbol: String) {
        viewModelScope.launch {
            val currentWatchlist = prefsRepository.watchlistSymbols.first()
            val nextPinned = symbol !in currentWatchlist
            prefsRepository.toggleWatchlist(symbol)
            val syncRepo = cloudSyncRepository
            val uid = currentUserId
            if (syncRepo != null && uid != null) {
                try {
                    syncRepo.setWatchlistSymbol(uid, symbol, nextPinned)
                    syncMetaFlow.update { it.copy(isCloudSynced = true, cloudSyncError = null) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    val root = unwrapFirestoreError(e) ?: e
                    syncMetaFlow.update {
                        it.copy(cloudSyncError = root.localizedMessage ?: "Failed to sync watchlist")
                    }
                }
            }
        }
    }

    private fun <T> Set<T>.toggle(item: T): Set<T> {
        return if (item in this) this - item else this + item
    }

    class Factory(
        private val marketRepository: MarketRepository,
        private val prefsRepository: UserPreferencesRepository,
        private val cloudSyncRepository: CloudSyncRepository? = null,
        private val currentUserId: String? = null
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return ScreenerViewModel(
                marketRepository = marketRepository,
                prefsRepository = prefsRepository,
                cloudSyncRepository = cloudSyncRepository,
                currentUserId = currentUserId
            ) as T
        }
    }
}
