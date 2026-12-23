package com.example.data.repository

import android.content.Context
import android.util.Log
import com.example.GrowApplication
import com.example.chartink.AtlasLiveAlertStore
import com.example.data.local.UserPreferencesRepository
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.IntradayStock
import com.example.domain.model.MarketIndex
import com.example.domain.model.PortfolioHolding
import com.example.util.MarketHoursUtil
import com.example.widget.PortfolioHoldingsWidgetProvider
import com.example.widget.PortfolioWidgetDataStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Single app-wide 100% free real-time quote & index hub ([MarketDataHub]) owned by [GrowApplication].
 *
 * Replaces duplicate per-screen polling loops across Screener, Portfolio, Watchlist, Market Sectors,
 * Indices, Charts, Alerts, and the Homescreen Widget with ONE foreground-gated loop polling the
 * UNION of:
 * - visible Screener symbols (top 25)
 * - Portfolio holdings
 * - Watchlist symbols
 * - active Price-Alert symbols
 * - open Chart symbol + Notification Watchlist + Chartink Atlas live symbols
 *
 * Cadence:
 * - Polls immediately FIRST, then delays (zero initial delay-before-poll).
 * - Foreground & IST market open (09:00–15:30 IST, Mon–Fri): every 1.8s (Fast Lane cascade:
 *   NSE Direct batch -> TradingView India scanner -> Yahoo Finance v7 fallback + Chartink push).
 * - Sector & broad index `allIndices` heatmap refresh: every 6s while market open, 60s when closed.
 * - Foreground & market closed: every 30s.
 * - Background / screen off (`!GrowApplication.isActivePollingAllowedFlow`): paused completely.
 *
 * Also pushes cleanly throttled (at most once every 4s) home-screen widget updates while the app UI
 * is in the foreground whenever portfolio prices change.
 */
typealias MarketDataHub = QuoteHub

data class LiveMarketTick(
    val symbol: String,
    val lastPrice: Double,
    val changePercent: Double? = null,
    val volume: Long? = null,
    val timestampMillis: Long = System.currentTimeMillis(),
    val source: String
)

enum class FeedFreshnessStatus(val label: String) {
    LIVE("LIVE"),
    DELAYED_STALE("DELAYED / STALE"),
    CLOSED("CLOSED")
}

data class FeedStatusSnapshot(
    val status: FeedFreshnessStatus = FeedFreshnessStatus.CLOSED,
    val fetchedAtMillis: Long = 0L,
    val exchangeTimestampMillis: Long = 0L,
    val hasFetchFailed: Boolean = false
)

class QuoteHub(
    private val appContext: Context,
    private val marketRepository: MarketRepository,
    private val prefsRepository: UserPreferencesRepository,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
) {
    enum class ActiveTab {
        SCREENER,
        CHARTINK_ATLAS,
        PORTFOLIO,
        WATCHLIST,
        MARKET_SECTORS,
        NEW_STOCKS
    }

    private val started = AtomicBoolean(false)
    private val _quotes = MutableStateFlow<Map<String, IntradayStock>>(emptyMap())
    val quotes: StateFlow<Map<String, IntradayStock>> = _quotes.asStateFlow()

    private val _lastPollMillis = MutableStateFlow(0L)
    val lastPollMillis: StateFlow<Long> = _lastPollMillis.asStateFlow()

    private val _lastFetchedAtMillis = MutableStateFlow(0L)
    val lastFetchedAtMillis: StateFlow<Long> = _lastFetchedAtMillis.asStateFlow()

    private val _lastExchangeTimestampMillis = MutableStateFlow(0L)
    val lastExchangeTimestampMillis: StateFlow<Long> = _lastExchangeTimestampMillis.asStateFlow()

    private val _lastFetchFailed = MutableStateFlow(false)
    val lastFetchFailed: StateFlow<Boolean> = _lastFetchFailed.asStateFlow()

    private val _feedStatus = MutableStateFlow(FeedStatusSnapshot())
    val feedStatus: StateFlow<FeedStatusSnapshot> = _feedStatus.asStateFlow()

    private val _indices = MutableStateFlow<Map<String, MarketIndex>>(emptyMap())
    val indices: StateFlow<Map<String, MarketIndex>> = _indices.asStateFlow()

    fun updateIndices(updates: Map<String, MarketIndex>) {
        if (updates.isEmpty()) return
        val merged = LinkedHashMap<String, MarketIndex>(_indices.value.size + updates.size)
        merged.putAll(_indices.value)
        merged.putAll(updates)
        _indices.value = merged
    }

    private val lastIndicesPollMillis = AtomicLong(0L)

    suspend fun refreshAllIndices(): Map<String, MarketIndex> {
        val fetched = runCatching { marketRepository.fetchNseSectoralIndices() }
            .getOrDefault(emptyMap())
        if (fetched.isNotEmpty()) {
            lastIndicesPollMillis.set(System.currentTimeMillis())
            updateIndices(fetched)
        }
        return _indices.value
    }

    /**
     * Single entry point for Chartink Atlas WebView DOM `MutationObserver` pushes so live ticks
     * flow exclusively through [MarketDataHub].
     */
    suspend fun ingestExternalLiveTicks(
        ticks: List<LiveMarketTick>,
        timeframe: ChartTimeframe = activeTimeframe
    ): Int {
        if (ticks.isEmpty()) return 0
        val updated = marketRepository.ingestExternalLiveTicks(ticks, timeframe)
        if (updated > 0) {
            val now = System.currentTimeMillis()
            val maxTickTs = ticks.maxOfOrNull { it.timestampMillis } ?: now
            notifyExternalPollResult(
                updatedCount = updated,
                exchangeTimestampMillis = maxTickTs,
                fetchedAtMillis = now
            )
        }
        return updated
    }

    @Volatile
    private var activeTab: ActiveTab = ActiveTab.SCREENER

    @Volatile
    private var activeTabSymbols: Set<String> = emptySet()

    @Volatile
    private var visibleScreenerSymbols: Set<String> = emptySet()

    @Volatile
    private var activeTimeframe: ChartTimeframe = ChartTimeframe.M5

    @Volatile
    private var latestPortfolioHoldings: List<PortfolioHolding> = emptyList()

    @Volatile
    private var latestPortfolioSymbols: Set<String> = emptySet()

    @Volatile
    private var latestWatchlistSymbols: Set<String> = UserPreferencesRepository.DEFAULT_WATCHLIST_SYMBOLS

    @Volatile
    private var latestPriceAlertSymbols: Set<String> = emptySet()

    @Volatile
    private var latestNotificationWatchlistSymbols: List<String> = emptyList()

    @Volatile
    private var latestNotificationHistorySymbols: List<String> = emptyList()

    @Volatile
    private var autoLiveEnabled: Boolean = true

    @Volatile
    private var afterHoursAutoEnabled: Boolean = false

    @Volatile
    private var offlineFlag: Boolean = false

    private val wakeSignal = Channel<Unit>(Channel.CONFLATED)
    private val inFlightPolls = ConcurrentHashMap<String, CompletableDeferred<Int>>()
    private val lastWidgetPushMillis = AtomicLong(0L)
    @Volatile
    private var lastWidgetPriceSignature: String = ""
    private var pollingJob: Job? = null

    fun start() {
        if (!started.compareAndSet(false, true)) return
        VolumeGainerEngine.initIfNeeded(appContext)

        // Mirror MarketRepository stock stream into QuoteHub's fast lookup StateFlow
        // and opportunistically push throttled foreground widget updates when portfolio prices change.
        scope.launch {
            var wasEmpty = true
            marketRepository.observeStocks()
                .catch { err ->
                    if (err is CancellationException) throw err
                    Log.w(TAG, "observeStocks error: ${err.message}")
                }
                .collect { stocks ->
                    if (stocks.isEmpty()) return@collect
                    val map = LinkedHashMap<String, IntradayStock>(stocks.size * 2)
                    var maxExchangeTs = 0L
                    var maxFetchedTs = 0L
                    for (stock in stocks) {
                        map[stock.metadata.symbol.uppercase(Locale.US)] = stock
                        if (stock.exchangeTimestampMillis > maxExchangeTs) {
                            maxExchangeTs = stock.exchangeTimestampMillis
                        }
                        if (stock.fetchedAtMillis > maxFetchedTs) {
                            maxFetchedTs = stock.fetchedAtMillis
                        }
                    }
                    _quotes.value = map
                    TechnicalScoreHub.updateFromStocks(stocks)
                    VolumeGainerEngine.updateFromStocks(stocks)
                    val vgTargets = LinkedHashSet<String>(
                        latestPortfolioSymbols.size + latestWatchlistSymbols.size + visibleScreenerSymbols.size
                    ).apply {
                        addAll(latestPortfolioSymbols)
                        addAll(latestWatchlistSymbols)
                        addAll(visibleScreenerSymbols)
                    }
                    if (vgTargets.isNotEmpty()) {
                        val liveVols = HashMap<String, Long>(vgTargets.size * 2)
                        for (sym in vgTargets) {
                            val vol = map[sym]?.volume
                            if (vol != null && vol > 0L) liveVols[sym] = vol
                        }
                        VolumeGainerEngine.ensureDailyHistory(vgTargets, liveVols)
                    }
                    if (maxExchangeTs > _lastExchangeTimestampMillis.value) {
                        _lastExchangeTimestampMillis.value = maxExchangeTs
                    }
                    if (maxFetchedTs > _lastFetchedAtMillis.value && stocks.any { !it.isFromCache }) {
                        // Only seed initial fetchedAt from cache if we haven't completed a live poll yet
                        if (_lastFetchedAtMillis.value == 0L) {
                            _lastFetchedAtMillis.value = maxFetchedTs
                        }
                    }
                    refreshFeedStatus()
                    if (wasEmpty) {
                        wasEmpty = false
                        if (_lastPollMillis.value == 0L) {
                            wakeSignal.trySend(Unit)
                        }
                    }
                    maybePushForegroundWidgetUpdate(map)
                }
        }

        // Periodic 1s freshness ticker while foregrounded so LIVE flips to DELAYED / STALE accurately
        scope.launch {
            GrowApplication.isActivePollingAllowedFlow.collectLatest { allowed ->
                if (!allowed) {
                    refreshFeedStatus()
                    return@collectLatest
                }
                while (isActive) {
                    refreshFeedStatus()
                    val tickDelay = if (MarketHoursUtil.isIndianMarketOpen()) 1_000L else 30_000L
                    delay(tickDelay)
                }
            }
        }

        // Observe portfolio holdings, watchlist, price alerts, and notification watchlist to keep
        // the tracked UNION always fresh with zero manual wiring from individual screens.
        scope.launch {
            prefsRepository.portfolioHoldings
                .catch { err -> if (err is CancellationException) throw err }
                .collect { holdings ->
                    latestPortfolioHoldings = holdings
                    latestPortfolioSymbols = holdings.mapTo(LinkedHashSet(holdings.size * 2)) {
                        it.symbol.trim().uppercase(Locale.US)
                    }
                    if (latestPortfolioSymbols.isNotEmpty()) {
                        VolumeGainerEngine.ensureDailyHistory(latestPortfolioSymbols)
                    }
                }
        }

        scope.launch {
            prefsRepository.watchlistSymbols
                .catch { err -> if (err is CancellationException) throw err }
                .collect { symbols ->
                    latestWatchlistSymbols = symbols.mapTo(LinkedHashSet(symbols.size * 2)) {
                        it.trim().uppercase(Locale.US)
                    }
                    if (latestWatchlistSymbols.isNotEmpty()) {
                        VolumeGainerEngine.ensureDailyHistory(latestWatchlistSymbols)
                    }
                }
        }

        scope.launch {
            prefsRepository.priceAlerts
                .catch { err -> if (err is CancellationException) throw err }
                .collect { alerts ->
                    latestPriceAlertSymbols = alerts.asSequence()
                        .filter { it.isEnabled && !it.isTriggered }
                        .map { it.symbol.trim().uppercase(Locale.US) }
                        .filter { it.isNotEmpty() }
                        .toSet()
                }
        }

        scope.launch {
            prefsRepository.newStocksWatchlist
                .catch { err -> if (err is CancellationException) throw err }
                .collect { entries ->
                    latestNotificationWatchlistSymbols = entries
                        .sortedByDescending { it.detectedAtMillis }
                        .map { it.symbol.trim().uppercase(Locale.US) }
                        .filter { it.isNotEmpty() }
                        .distinct()
                        .take(18)
                }
        }

        scope.launch {
            prefsRepository.newStockAlertHistory
                .catch { err -> if (err is CancellationException) throw err }
                .collect { entries ->
                    latestNotificationHistorySymbols = entries
                        .sortedByDescending { it.detectedAtMillis }
                        .map { it.symbol.trim().uppercase(Locale.US) }
                        .filter { it.isNotEmpty() }
                        .distinct()
                        .take(12)
                }
        }

        // ONE unified foreground-gated polling loop (Fast Lane: 2s during market hours).
        // Pauses completely whenever app is not STARTED or screen is off.
        pollingJob = scope.launch {
            GrowApplication.isActivePollingAllowedFlow
                .collectLatest { pollingAllowed ->
                    if (!pollingAllowed) return@collectLatest
                    // On resume: emit cached StateFlow immediately and only fire an immediate
                    // silent refresh when fetchedAt > 10s old (or never fetched yet).
                    val resumeAge = System.currentTimeMillis() - _lastFetchedAtMillis.value
                    if (_lastFetchedAtMillis.value > 0L && resumeAge in 0L..TAB_RESUME_REFRESH_THRESHOLD_MS) {
                        withTimeoutOrNull(TAB_RESUME_REFRESH_THRESHOLD_MS - resumeAge) {
                            wakeSignal.receive()
                        }
                    }
                    while (isActive) {
                        val now = System.currentTimeMillis()
                        val marketOpen = MarketHoursUtil.isIndianMarketOpen(now)
                        val unionSymbols = buildTrackedSymbolUnion()

                        val shouldPollNow = autoLiveEnabled &&
                            !offlineFlag &&
                            unionSymbols.isNotEmpty() &&
                            (marketOpen || afterHoursAutoEnabled || _lastPollMillis.value == 0L)

                        if (shouldPollNow) {
                            runCatching {
                                pollDeduplicated(
                                    symbols = unionSymbols,
                                    timeframe = activeTimeframe,
                                    forceRefresh = false
                                )
                            }.onFailure { err ->
                                if (err is CancellationException) throw err
                                _lastFetchFailed.value = true
                                refreshFeedStatus()
                                Log.w(TAG, "MarketDataHub poll error: ${err.message}")
                            }
                        }

                        // Keep Sectors & Broad Indices heatmap live via batched NSE allIndices
                        val minIndicesInterval = if (marketOpen) INDICES_OPEN_POLL_MS else INDICES_CLOSED_POLL_MS
                        val shouldPollIndices = autoLiveEnabled &&
                            !offlineFlag &&
                            (lastIndicesPollMillis.get() == 0L ||
                                (now - lastIndicesPollMillis.get()) >= minIndicesInterval)
                        if (shouldPollIndices) {
                            lastIndicesPollMillis.set(now)
                            scope.launch {
                                runCatching { refreshAllIndices() }
                            }
                        }

                        val nextDelayMs = computeNextDelayMillis(
                            marketOpen = MarketHoursUtil.isIndianMarketOpen(),
                            afterHoursEnabled = afterHoursAutoEnabled
                        )
                        withTimeoutOrNull(nextDelayMs) {
                            wakeSignal.receive()
                        }
                    }
                }
        }
    }

    fun isStaleForRefresh(maxAgeMillis: Long = TAB_RESUME_REFRESH_THRESHOLD_MS): Boolean {
        val last = _lastFetchedAtMillis.value
        return last <= 0L || (System.currentTimeMillis() - last) > maxAgeMillis
    }

    fun onAppResumed() {
        refreshFeedStatus()
        if (!offlineFlag && isStaleForRefresh(TAB_RESUME_REFRESH_THRESHOLD_MS)) {
            wakeSignal.trySend(Unit)
        }
    }

    fun notifyExternalPollResult(
        updatedCount: Int,
        exchangeTimestampMillis: Long = 0L,
        fetchedAtMillis: Long = System.currentTimeMillis()
    ) {
        if (updatedCount > 0) {
            _lastPollMillis.value = fetchedAtMillis
            _lastFetchedAtMillis.value = fetchedAtMillis
            _lastFetchFailed.value = false
            val resolvedExchange = exchangeTimestampMillis.takeIf { it > 0L }
                ?: marketRepository.getLatestExchangeTimestampMillis()
            if (resolvedExchange > _lastExchangeTimestampMillis.value) {
                _lastExchangeTimestampMillis.value = resolvedExchange
            }
        } else if (MarketHoursUtil.isIndianMarketOpen(fetchedAtMillis)) {
            _lastFetchFailed.value = true
        }
        refreshFeedStatus(fetchedAtMillis)
    }

    fun computeFeedStatus(nowMillis: Long = System.currentTimeMillis()): FeedStatusSnapshot {
        val marketOpen = MarketHoursUtil.isIndianMarketOpen(nowMillis)
        val fetchedAt = _lastFetchedAtMillis.value
        val exchangeTs = _lastExchangeTimestampMillis.value.takeIf { it > 0L }
            ?: marketRepository.getLatestExchangeTimestampMillis()
        val failed = offlineFlag || _lastFetchFailed.value
        val ageMs = if (fetchedAt > 0L) (nowMillis - fetchedAt).coerceAtLeast(0L) else Long.MAX_VALUE
        val status = when {
            !marketOpen -> FeedFreshnessStatus.CLOSED
            failed || fetchedAt <= 0L || ageMs > STALE_THRESHOLD_MS -> FeedFreshnessStatus.DELAYED_STALE
            ageMs < LIVE_THRESHOLD_MS -> FeedFreshnessStatus.LIVE
            else -> FeedFreshnessStatus.DELAYED_STALE
        }
        return FeedStatusSnapshot(
            status = status,
            fetchedAtMillis = fetchedAt,
            exchangeTimestampMillis = exchangeTs,
            hasFetchFailed = failed
        )
    }

    private fun refreshFeedStatus(nowMillis: Long = System.currentTimeMillis()) {
        val next = computeFeedStatus(nowMillis)
        if (_feedStatus.value != next) {
            _feedStatus.value = next
        }
    }

    fun setActiveTab(
        tab: ActiveTab,
        extraSymbols: Collection<String> = emptyList()
    ) {
        val tabChanged = activeTab != tab
        activeTab = tab
        if (extraSymbols.isNotEmpty()) {
            activeTabSymbols = extraSymbols.mapNotNull { raw ->
                raw.trim().uppercase(Locale.US).takeIf { it.isNotEmpty() }
            }.toCollection(LinkedHashSet())
        } else if (tabChanged) {
            activeTabSymbols = emptySet()
        }
        if (tabChanged && !offlineFlag && isStaleForRefresh(TAB_RESUME_REFRESH_THRESHOLD_MS)) {
            wakeSignal.trySend(Unit)
        }
    }

    fun updateScreenerVisibleSymbols(symbols: Collection<String>) {
        val clean = LinkedHashSet<String>(symbols.size * 2)
        for (raw in symbols) {
            val sym = raw.trim().uppercase(Locale.US)
            if (sym.isNotEmpty()) clean.add(sym)
            if (clean.size >= VISIBLE_SCREENER_LIMIT) break
        }
        visibleScreenerSymbols = clean
        if (clean.isNotEmpty()) {
            val quoteSnapshot = _quotes.value
            val liveVols = HashMap<String, Long>(clean.size)
            for (sym in clean) {
                val vol = quoteSnapshot[sym]?.volume
                if (vol != null && vol > 0L) liveVols[sym] = vol
            }
            VolumeGainerEngine.ensureDailyHistory(clean, liveVols)
        }
    }

    fun updateActiveTimeframe(timeframe: ChartTimeframe) {
        activeTimeframe = timeframe
    }

    fun updateSyncPreferences(
        isAutoLiveEnabled: Boolean,
        isAfterHoursAutoEnabled: Boolean,
        isOffline: Boolean
    ) {
        val shouldWake = (!autoLiveEnabled && isAutoLiveEnabled) ||
            (!afterHoursAutoEnabled && isAfterHoursAutoEnabled) ||
            (offlineFlag && !isOffline)
        autoLiveEnabled = isAutoLiveEnabled
        afterHoursAutoEnabled = isAfterHoursAutoEnabled
        offlineFlag = isOffline
        if (shouldWake) {
            wakeSignal.trySend(Unit)
        }
    }

    fun triggerImmediatePoll(
        extraSymbols: Collection<String> = emptyList(),
        forceRefresh: Boolean = true
    ) {
        if (offlineFlag) return
        scope.launch {
            val targets = buildTrackedSymbolUnion(extraSymbols)
            if (targets.isEmpty()) return@launch
            runCatching {
                pollDeduplicated(
                    symbols = targets,
                    timeframe = activeTimeframe,
                    forceRefresh = forceRefresh
                )
            }.onFailure { err ->
                if (err is CancellationException) throw err
                Log.w(TAG, "Immediate poll error: ${err.message}")
            }
        }
    }

    /**
     * In-flight de-duplication: concurrent callers requesting the same symbol set share ONE
     * [CompletableDeferred] instead of issuing duplicate HTTP calls.
     */
    suspend fun pollDeduplicated(
        symbols: Set<String>,
        timeframe: ChartTimeframe = activeTimeframe,
        forceRefresh: Boolean = false
    ): Int {
        if (symbols.isEmpty()) return 0
        val sortedKey = buildString(symbols.size * 12) {
            append(timeframe.name)
            append('|')
            append(if (forceRefresh) '1' else '0')
            append('|')
            symbols.asSequence()
                .map { it.trim().uppercase(Locale.US) }
                .filter { it.isNotEmpty() }
                .sorted()
                .forEach { sym ->
                    append(sym)
                    append(',')
                }
        }

        val deferred = CompletableDeferred<Int>()
        val existing = inFlightPolls.putIfAbsent(sortedKey, deferred)
        if (existing != null) {
            return runCatching { existing.await() }.getOrDefault(0)
        }

        return try {
            val updated = marketRepository.pollFastLaneQuotes(
                visibleSymbols = symbols,
                timeframe = timeframe,
                forceRefresh = forceRefresh
            )
            val now = System.currentTimeMillis()
            if (updated > 0) {
                _lastPollMillis.value = now
                _lastFetchedAtMillis.value = now
                _lastFetchFailed.value = false
                val latestExchangeTs = marketRepository.getLatestExchangeTimestampMillis()
                if (latestExchangeTs > _lastExchangeTimestampMillis.value) {
                    _lastExchangeTimestampMillis.value = latestExchangeTs
                }
            } else if (MarketHoursUtil.isIndianMarketOpen(now)) {
                _lastFetchFailed.value = true
            } else if (marketRepository.hasCachedUniverse()) {
                _lastPollMillis.value = now
            }
            refreshFeedStatus(now)
            deferred.complete(updated)
            updated
        } catch (e: CancellationException) {
            deferred.cancel(e)
            throw e
        } catch (t: Throwable) {
            _lastFetchFailed.value = true
            refreshFeedStatus()
            deferred.complete(0)
            0
        } finally {
            inFlightPolls.remove(sortedKey, deferred)
        }
    }

    fun buildTrackedSymbolUnion(extraSymbols: Collection<String> = emptyList()): Set<String> {
        val union = LinkedHashSet<String>(96)
        marketRepository.getActiveOpenChartSymbol()?.let { union.add(it.uppercase(Locale.US)) }
        extraSymbols.asSequence()
            .map { it.trim().uppercase(Locale.US) }
            .filter { it.isNotEmpty() }
            .take(VISIBLE_SCREENER_LIMIT)
            .forEach { union.add(it) }
        activeTabSymbols.forEach { union.add(it) }

        fun addAtlasSymbols() {
            AtlasLiveAlertStore.state.value.symbolsInOrder.asSequence().take(15).forEach { raw ->
                val sym = raw.trim().uppercase(Locale.US)
                if (sym.isNotEmpty()) {
                    union.add(if (sym.contains('.')) sym else "$sym.NS")
                }
            }
        }

        // Prioritize the currently visible tab's symbols immediately after openChart & extraSymbols,
        // while still keeping active alerts, portfolio, watchlist, and visible screener updated.
        when (activeTab) {
            ActiveTab.PORTFOLIO -> {
                latestPortfolioSymbols.forEach { union.add(it) }
                latestPriceAlertSymbols.forEach { union.add(it) }
                latestWatchlistSymbols.forEach { union.add(it) }
            }
            ActiveTab.WATCHLIST -> {
                latestWatchlistSymbols.forEach { union.add(it) }
                latestPriceAlertSymbols.forEach { union.add(it) }
                latestPortfolioSymbols.forEach { union.add(it) }
            }
            ActiveTab.CHARTINK_ATLAS -> {
                addAtlasSymbols()
                latestPriceAlertSymbols.forEach { union.add(it) }
                latestPortfolioSymbols.forEach { union.add(it) }
                latestWatchlistSymbols.forEach { union.add(it) }
            }
            ActiveTab.NEW_STOCKS -> {
                latestNotificationWatchlistSymbols.forEach { union.add(it) }
                latestNotificationHistorySymbols.forEach { union.add(it) }
                latestPriceAlertSymbols.forEach { union.add(it) }
                latestPortfolioSymbols.forEach { union.add(it) }
                latestWatchlistSymbols.forEach { union.add(it) }
            }
            ActiveTab.MARKET_SECTORS,
            ActiveTab.SCREENER -> {
                visibleScreenerSymbols.asSequence().take(VISIBLE_SCREENER_LIMIT).forEach { union.add(it) }
                latestPriceAlertSymbols.forEach { union.add(it) }
                latestPortfolioSymbols.forEach { union.add(it) }
                latestWatchlistSymbols.forEach { union.add(it) }
            }
        }

        marketRepository.getPromotedFastLaneSymbols(limit = 16).forEach { union.add(it.uppercase(Locale.US)) }
        visibleScreenerSymbols.asSequence().take(VISIBLE_SCREENER_LIMIT).forEach { union.add(it) }
        addAtlasSymbols()
        latestNotificationWatchlistSymbols.forEach { union.add(it) }
        latestNotificationHistorySymbols.forEach { union.add(it) }
        return union
    }

    private fun maybePushForegroundWidgetUpdate(stocksBySymbol: Map<String, IntradayStock>) {
        if (!GrowApplication.isActivePollingAllowed()) return
        val holdings = latestPortfolioHoldings
        if (holdings.isEmpty()) return
        if (!PortfolioHoldingsWidgetProvider.hasPinnedWidgets(appContext)) return

        val now = System.currentTimeMillis()
        val lastPush = lastWidgetPushMillis.get()
        val snapshot = PortfolioWidgetDataStore.buildSnapshotFromLiveQuotes(
            holdings = holdings,
            stocks = stocksBySymbol.values.toList(),
            nowMillis = now
        )
        val priceSig = buildString(snapshot.holdings.size * 18) {
            for (h in snapshot.holdings) {
                append(h.symbol)
                append(':')
                append(Math.round(h.ltp * 100.0))
                append(':')
                append(Math.round(h.dayChangePct * 100.0))
                append(';')
            }
        }
        // Throttle widget pushes to protect battery while keeping prices & Synced timestamp fresh
        val elapsedSincePush = now - lastPush
        if (priceSig == lastWidgetPriceSignature && elapsedSincePush < 60_000L) {
            return
        }
        if (elapsedSincePush < WIDGET_PUSH_MIN_INTERVAL_MS && lastPush > 0L) {
            return
        }
        if (!lastWidgetPushMillis.compareAndSet(lastPush, now)) return
        lastWidgetPriceSignature = priceSig

        runCatching {
            val finalSnapshot = if (snapshot.sparklinePoints.size >= 2) {
                snapshot
            } else {
                val prev = PortfolioWidgetDataStore.loadSnapshot(appContext)
                val hist = prev.sparklinePoints.filter { it.isFinite() && it > 0.0 }.toMutableList()
                if (snapshot.totalValue.isFinite() && snapshot.totalValue > 0.0) {
                    if (hist.isEmpty() || kotlin.math.abs(hist.last() - snapshot.totalValue) > 0.01) {
                        hist.add(snapshot.totalValue)
                    }
                }
                snapshot.copy(sparklinePoints = if (hist.size > 24) hist.takeLast(24) else hist)
            }
            PortfolioWidgetDataStore.saveSnapshot(appContext, finalSnapshot)
            PortfolioHoldingsWidgetProvider.updateAllWidgets(appContext, isSyncing = false)
        }.onFailure { err ->
            Log.w(TAG, "Foreground widget push failed: ${err.message}")
        }
    }

    companion object {
        private const val TAG = "MarketDataHub"
        const val FOREGROUND_OPEN_POLL_MS = 1_800L
        const val CLOSED_MARKET_POLL_MS = 30_000L
        const val INDICES_OPEN_POLL_MS = 6_000L
        const val INDICES_CLOSED_POLL_MS = 60_000L
        const val WIDGET_PUSH_MIN_INTERVAL_MS = 4_000L
        const val LIVE_THRESHOLD_MS = 15_000L
        const val STALE_THRESHOLD_MS = 30_000L
        const val TAB_RESUME_REFRESH_THRESHOLD_MS = 10_000L
        const val VISIBLE_SCREENER_LIMIT = 25

        internal fun computeNextDelayMillis(
            marketOpen: Boolean,
            afterHoursEnabled: Boolean
        ): Long = when {
            marketOpen || afterHoursEnabled -> FOREGROUND_OPEN_POLL_MS
            else -> CLOSED_MARKET_POLL_MS
        }
    }
}
