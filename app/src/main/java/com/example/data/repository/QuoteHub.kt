package com.example.data.repository

import android.content.Context
import android.util.Log
import com.example.GrowApplication
import com.example.chartink.AtlasLiveAlertStore
import com.example.data.local.UserPreferencesRepository
import com.example.data.remote.broker.BrokerLiveWebSocketManager
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.IntradayStock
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs

/**
 * Single app-wide real-time quote hub owned by [GrowApplication].
 *
 * Replaces duplicate per-screen polling loops across Screener, Portfolio, and Watchlist with
 * ONE foreground-gated loop that polls the UNION of:
 * - visible Screener symbols (top 25)
 * - Portfolio holdings
 * - Watchlist symbols
 * - active Price-Alert symbols
 * - open Chart symbol + Notification Watchlist + Atlas live symbols
 *
 * Cadence:
 * - Polls immediately FIRST, then delays (zero initial delay-before-poll).
 * - Foreground & market open (HTTP): every 3s.
 * - Foreground & Broker WebSocket streaming: WebSocket ticks are primary (350ms batch flush);
 *   HTTP polls every 15s as a safety net.
 * - Foreground & market closed: every 30s.
 * - Background / screen off (`!GrowApplication.isActivePollingAllowedFlow`): paused completely.
 *
 * Also pushes throttled (at most once every 5s) home-screen widget updates while the app UI
 * is in the foreground whenever portfolio prices change.
 */
class QuoteHub(
    private val appContext: Context,
    private val marketRepository: MarketRepository,
    private val prefsRepository: UserPreferencesRepository,
    private val brokerLiveWebSocketManager: BrokerLiveWebSocketManager? = null,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
) {
    private val started = AtomicBoolean(false)
    private val _quotes = MutableStateFlow<Map<String, IntradayStock>>(emptyMap())
    val quotes: StateFlow<Map<String, IntradayStock>> = _quotes.asStateFlow()

    private val _lastPollMillis = MutableStateFlow(0L)
    val lastPollMillis: StateFlow<Long> = _lastPollMillis.asStateFlow()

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

    private val inFlightPolls = ConcurrentHashMap<String, CompletableDeferred<Int>>()
    private val lastWidgetPushMillis = AtomicLong(0L)
    @Volatile
    private var lastWidgetPriceSignature: String = ""
    private var pollingJob: Job? = null

    fun start() {
        if (!started.compareAndSet(false, true)) return

        // Mirror MarketRepository stock stream into QuoteHub's fast lookup StateFlow
        // and opportunistically push throttled foreground widget updates when portfolio prices change.
        scope.launch {
            marketRepository.observeStocks()
                .catch { err ->
                    if (err is CancellationException) throw err
                    Log.w(TAG, "observeStocks error: ${err.message}")
                }
                .collect { stocks ->
                    if (stocks.isEmpty()) return@collect
                    val map = LinkedHashMap<String, IntradayStock>(stocks.size * 2)
                    for (stock in stocks) {
                        map[stock.metadata.symbol.uppercase(Locale.US)] = stock
                    }
                    _quotes.value = map
                    maybePushForegroundWidgetUpdate(map)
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
                    syncBrokerTrackedSymbols()
                }
        }

        scope.launch {
            prefsRepository.watchlistSymbols
                .catch { err -> if (err is CancellationException) throw err }
                .collect { symbols ->
                    latestWatchlistSymbols = symbols.mapTo(LinkedHashSet(symbols.size * 2)) {
                        it.trim().uppercase(Locale.US)
                    }
                    syncBrokerTrackedSymbols()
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
                    syncBrokerTrackedSymbols()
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

        // ONE unified foreground-gated polling loop.
        // Pauses completely whenever app is not STARTED or screen is off.
        pollingJob = scope.launch {
            GrowApplication.isActivePollingAllowedFlow
                .collectLatest { pollingAllowed ->
                    if (!pollingAllowed) return@collectLatest
                    // Poll FIRST, then delay (fixes delay-before-poll latency).
                    while (isActive) {
                        val marketOpen = MarketHoursUtil.isIndianMarketOpen()
                        val brokerStreaming = brokerLiveWebSocketManager?.isConnectedAndStreaming == true
                        val unionSymbols = buildTrackedSymbolUnion()

                        if (unionSymbols.isNotEmpty()) {
                            brokerLiveWebSocketManager?.updateTrackedSymbols(unionSymbols)
                        }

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
                                Log.w(TAG, "QuoteHub poll error: ${err.message}")
                            }
                        }

                        val nextDelayMs = computeNextDelayMillis(
                            marketOpen = MarketHoursUtil.isIndianMarketOpen(),
                            afterHoursEnabled = afterHoursAutoEnabled,
                            brokerStreaming = brokerLiveWebSocketManager?.isConnectedAndStreaming == true
                        )
                        delay(nextDelayMs)
                    }
                }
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
        syncBrokerTrackedSymbols()
    }

    fun updateActiveTimeframe(timeframe: ChartTimeframe) {
        activeTimeframe = timeframe
    }

    fun updateSyncPreferences(
        isAutoLiveEnabled: Boolean,
        isAfterHoursAutoEnabled: Boolean,
        isOffline: Boolean
    ) {
        autoLiveEnabled = isAutoLiveEnabled
        afterHoursAutoEnabled = isAfterHoursAutoEnabled
        offlineFlag = isOffline
    }

    fun triggerImmediatePoll(
        extraSymbols: Collection<String> = emptyList(),
        forceRefresh: Boolean = true
    ) {
        if (offlineFlag) return
        scope.launch {
            val targets = buildTrackedSymbolUnion(extraSymbols)
            if (targets.isEmpty()) return@launch
            brokerLiveWebSocketManager?.updateTrackedSymbols(targets)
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
            _lastPollMillis.value = System.currentTimeMillis()
            deferred.complete(updated)
            updated
        } catch (e: CancellationException) {
            deferred.cancel(e)
            throw e
        } catch (t: Throwable) {
            deferred.complete(0)
            0
        } finally {
            inFlightPolls.remove(sortedKey, deferred)
        }
    }

    fun buildTrackedSymbolUnion(extraSymbols: Collection<String> = emptyList()): Set<String> {
        val union = LinkedHashSet<String>(64)
        marketRepository.getActiveOpenChartSymbol()?.let { union.add(it.uppercase(Locale.US)) }
        marketRepository.getPromotedFastLaneSymbols(limit = 16).forEach { union.add(it.uppercase(Locale.US)) }
        latestPortfolioSymbols.forEach { union.add(it) }
        latestWatchlistSymbols.forEach { union.add(it) }
        latestPriceAlertSymbols.forEach { union.add(it) }
        latestNotificationWatchlistSymbols.forEach { union.add(it) }
        latestNotificationHistorySymbols.forEach { union.add(it) }
        extraSymbols.asSequence()
            .map { it.trim().uppercase(Locale.US) }
            .filter { it.isNotEmpty() }
            .take(VISIBLE_SCREENER_LIMIT)
            .forEach { union.add(it) }
        visibleScreenerSymbols.asSequence().take(VISIBLE_SCREENER_LIMIT).forEach { union.add(it) }
        AtlasLiveAlertStore.state.value.symbolsInOrder.asSequence().take(10).forEach { raw ->
            val sym = raw.trim().uppercase(Locale.US)
            if (sym.isNotEmpty()) {
                union.add(if (sym.contains('.')) sym else "$sym.NS")
            }
        }
        return union
    }

    private fun syncBrokerTrackedSymbols() {
        val manager = brokerLiveWebSocketManager ?: return
        val union = buildTrackedSymbolUnion()
        if (union.isNotEmpty()) {
            manager.updateTrackedSymbols(union)
        }
    }

    private fun maybePushForegroundWidgetUpdate(stocksBySymbol: Map<String, IntradayStock>) {
        if (!GrowApplication.isActivePollingAllowed()) return
        val holdings = latestPortfolioHoldings
        if (holdings.isEmpty()) return
        if (!PortfolioHoldingsWidgetProvider.hasPinnedWidgets(appContext)) return

        val now = System.currentTimeMillis()
        val lastPush = lastWidgetPushMillis.get()
        if ((now - lastPush) < FOREGROUND_WIDGET_PUSH_MIN_INTERVAL_MS) return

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
        if (priceSig == lastWidgetPriceSignature && (now - lastPush) < 60_000L) {
            return
        }
        if (!lastWidgetPushMillis.compareAndSet(lastPush, now)) return
        lastWidgetPriceSignature = priceSig

        runCatching {
            PortfolioWidgetDataStore.saveSnapshot(appContext, snapshot)
            PortfolioHoldingsWidgetProvider.updateAllWidgets(appContext, isSyncing = false)
        }.onFailure { err ->
            Log.w(TAG, "Foreground widget push failed: ${err.message}")
        }
    }

    companion object {
        private const val TAG = "QuoteHub"
        const val FOREGROUND_OPEN_POLL_MS = 3_000L
        const val BROKER_WS_SAFETY_POLL_MS = 15_000L
        const val CLOSED_MARKET_POLL_MS = 30_000L
        const val FOREGROUND_WIDGET_PUSH_MIN_INTERVAL_MS = 5_000L
        const val VISIBLE_SCREENER_LIMIT = 25

        internal fun computeNextDelayMillis(
            marketOpen: Boolean,
            afterHoursEnabled: Boolean,
            brokerStreaming: Boolean
        ): Long = when {
            brokerStreaming && (marketOpen || afterHoursEnabled) -> BROKER_WS_SAFETY_POLL_MS
            marketOpen || afterHoursEnabled -> FOREGROUND_OPEN_POLL_MS
            else -> CLOSED_MARKET_POLL_MS
        }
    }
}
