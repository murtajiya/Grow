package com.example.data.repository

import android.content.Context
import android.util.Log
import com.example.GrowApplication
import com.example.chartink.AtlasLiveAlertStore
import com.example.data.local.UserPreferencesRepository
import com.example.data.remote.DataFreshnessPolicy
import com.example.data.remote.DataUsageTracker
import com.example.domain.indicator.FinancialAnalysisCalculator
import com.example.domain.indicator.ScreenerCriteria
import com.example.domain.indicator.ScreenerEvaluator
import com.example.domain.indicator.defaultCriteriaForTab
import com.example.domain.indicator.toCriteria
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.GrowwScreenerTab
import com.example.domain.model.IntradayStock
import com.example.domain.model.MarketCapMinFilter
import com.example.domain.model.MarketIndex
import com.example.domain.model.OhlcCandle
import com.example.domain.model.PortfolioHolding
import com.example.domain.model.SavedScreener
import com.example.domain.model.ScoreRating
import com.example.domain.model.StockPriceAlert
import com.example.domain.indicator.TechnicalIndicators
import com.example.domain.indicator.UnifiedScoreEngine
import com.example.notifications.AlertMonitorStatus
import com.example.notifications.BackgroundAlertMonitorStore
import com.example.notifications.NewDetectedStockEntry
import com.example.notifications.NewStockAlertNotificationItem
import com.example.notifications.PriceAlertNotifier
import com.example.notifications.ScreenerAlertNotifier
import com.example.notifications.ScreenerNewStockAlertTracker
import com.example.notifications.TechnicalLevelAlertEngine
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
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Collections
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
 * - Sector & broad index `allIndices` heatmap refresh: every 6s while market open, paused when closed.
 * - Foreground & market closed: paused (on-demand refresh only when opening app or tapping Refresh).
 * - Background / screen off (`!GrowApplication.isActivePollingAllowedFlow`): paused completely.
 *
 * Also pushes cleanly throttled (at most once every 20s) home-screen widget updates while the app UI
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
    DELAYED("DELAYED"),
    STALE("STALE"),
    UNVERIFIED("UNVERIFIED"),
    CLOSED("CLOSED")
}

enum class QuoteTimestampSource(val label: String) {
    EXCHANGE("Exchange"),
    FETCH_ONLY("Fetch Only"),
    NONE("No Timestamp")
}

data class StockFreshnessAssessment(
    val symbol: String,
    val status: FeedFreshnessStatus,
    val timestampSource: QuoteTimestampSource,
    val exchangeTimestampMillis: Long,
    val fetchedAtMillis: Long,
    val lastUpdatedMillis: Long,
    val ageMillis: Long?,
    val isEligibleForPriceAlert: Boolean,
    val isEligibleForScreenerAlert: Boolean,
    val reason: String
) {
    fun shortAlertLabel(): String = when (status) {
        FeedFreshnessStatus.LIVE -> "LIVE (${timestampSource.label} ts)"
        FeedFreshnessStatus.DELAYED -> {
            val mins = ((ageMillis ?: 0L) / 60_000L).coerceAtLeast(1L)
            "DELAYED ${mins}m (${timestampSource.label} ts)"
        }
        FeedFreshnessStatus.STALE -> "STALE"
        FeedFreshnessStatus.UNVERIFIED -> "UNVERIFIED (${timestampSource.label})"
        FeedFreshnessStatus.CLOSED -> "CLOSED"
    }
}

/**
 * Single authoritative per-stock quote freshness evaluator shared across [QuoteHub],
 * [com.example.service.LiveMarketForegroundService], and [com.example.notifications.ScreenerAlertWorker].
 *
 * Rules:
 * - Evaluates every stock independently (never `stocks.any { fresh }`).
 * - Prefers verified [IntradayStock.exchangeTimestampMillis]; retains [fetchedAtMillis] and
 *   [lastUpdatedMillis] separately.
 * - A recent fetch time alone NEVER proves a quote is real-time (`UNVERIFIED` when no verified
 *   exchange timestamp is present).
 * - Suppresses live price/technical/volume alerts for cached, stale, delayed, unverified, or invalid quotes.
 * - Uses a separate, wider window (`LIVE` or `DELAYED`) for screener membership alerts.
 */
object QuoteFreshnessEvaluator {
    const val DEFAULT_LIVE_FEED_MAX_AGE_MS = 20_000L
    const val DEFAULT_LIVE_ALERT_MAX_AGE_MS = 60_000L
    const val DEFAULT_DELAYED_MAX_AGE_MS = 15L * 60L * 1000L
    const val FUTURE_SKEW_TOLERANCE_MS = 60_000L

    fun evaluateStock(
        stock: IntradayStock,
        nowMillis: Long,
        marketOpen: Boolean,
        liveMaxAgeMs: Long = DEFAULT_LIVE_ALERT_MAX_AGE_MS,
        delayedMaxAgeMs: Long = DEFAULT_DELAYED_MAX_AGE_MS
    ): StockFreshnessAssessment {
        val sym = stock.metadata.symbol.trim().uppercase(Locale.US)
        val priceValid = stock.lastPrice.isFinite() && stock.lastPrice > 0.0
        val hasExchangeTs = stock.exchangeTimestampMillis > 0L
        val hasFetchTs = stock.fetchedAtMillis > 0L || stock.lastUpdatedMillis > 0L

        if (!priceValid) {
            return StockFreshnessAssessment(
                symbol = sym,
                status = FeedFreshnessStatus.STALE,
                timestampSource = if (hasExchangeTs) QuoteTimestampSource.EXCHANGE else if (hasFetchTs) QuoteTimestampSource.FETCH_ONLY else QuoteTimestampSource.NONE,
                exchangeTimestampMillis = stock.exchangeTimestampMillis,
                fetchedAtMillis = stock.fetchedAtMillis,
                lastUpdatedMillis = stock.lastUpdatedMillis,
                ageMillis = null,
                isEligibleForPriceAlert = false,
                isEligibleForScreenerAlert = false,
                reason = "Invalid or non-positive price"
            )
        }
        if (stock.isFromCache) {
            val age = if (hasExchangeTs) (nowMillis - stock.exchangeTimestampMillis).coerceAtLeast(0L) else null
            return StockFreshnessAssessment(
                symbol = sym,
                status = FeedFreshnessStatus.STALE,
                timestampSource = if (hasExchangeTs) QuoteTimestampSource.EXCHANGE else if (hasFetchTs) QuoteTimestampSource.FETCH_ONLY else QuoteTimestampSource.NONE,
                exchangeTimestampMillis = stock.exchangeTimestampMillis,
                fetchedAtMillis = stock.fetchedAtMillis,
                lastUpdatedMillis = stock.lastUpdatedMillis,
                ageMillis = age,
                isEligibleForPriceAlert = false,
                isEligibleForScreenerAlert = false,
                reason = "Cached quote"
            )
        }
        if (!marketOpen) {
            val age = if (hasExchangeTs) (nowMillis - stock.exchangeTimestampMillis).coerceAtLeast(0L) else null
            return StockFreshnessAssessment(
                symbol = sym,
                status = FeedFreshnessStatus.CLOSED,
                timestampSource = if (hasExchangeTs) QuoteTimestampSource.EXCHANGE else if (hasFetchTs) QuoteTimestampSource.FETCH_ONLY else QuoteTimestampSource.NONE,
                exchangeTimestampMillis = stock.exchangeTimestampMillis,
                fetchedAtMillis = stock.fetchedAtMillis,
                lastUpdatedMillis = stock.lastUpdatedMillis,
                ageMillis = age,
                isEligibleForPriceAlert = false,
                isEligibleForScreenerAlert = false,
                reason = "Market closed"
            )
        }
        if (!hasExchangeTs) {
            val fetchTs = maxOf(stock.fetchedAtMillis, stock.lastUpdatedMillis)
            val fetchAge = if (fetchTs > 0L) (nowMillis - fetchTs).coerceAtLeast(0L) else null
            return StockFreshnessAssessment(
                symbol = sym,
                status = FeedFreshnessStatus.UNVERIFIED,
                timestampSource = if (hasFetchTs) QuoteTimestampSource.FETCH_ONLY else QuoteTimestampSource.NONE,
                exchangeTimestampMillis = 0L,
                fetchedAtMillis = stock.fetchedAtMillis,
                lastUpdatedMillis = stock.lastUpdatedMillis,
                ageMillis = fetchAge,
                isEligibleForPriceAlert = false,
                isEligibleForScreenerAlert = false,
                reason = "Missing verified exchange timestamp (fetch time alone is insufficient)"
            )
        }

        val rawAgeMs = nowMillis - stock.exchangeTimestampMillis
        if (rawAgeMs < -FUTURE_SKEW_TOLERANCE_MS) {
            return StockFreshnessAssessment(
                symbol = sym,
                status = FeedFreshnessStatus.UNVERIFIED,
                timestampSource = QuoteTimestampSource.EXCHANGE,
                exchangeTimestampMillis = stock.exchangeTimestampMillis,
                fetchedAtMillis = stock.fetchedAtMillis,
                lastUpdatedMillis = stock.lastUpdatedMillis,
                ageMillis = rawAgeMs,
                isEligibleForPriceAlert = false,
                isEligibleForScreenerAlert = false,
                reason = "Future-skewed exchange timestamp"
            )
        }

        val ageMs = rawAgeMs.coerceAtLeast(0L)
        return when {
            ageMs <= liveMaxAgeMs -> StockFreshnessAssessment(
                symbol = sym,
                status = FeedFreshnessStatus.LIVE,
                timestampSource = QuoteTimestampSource.EXCHANGE,
                exchangeTimestampMillis = stock.exchangeTimestampMillis,
                fetchedAtMillis = stock.fetchedAtMillis,
                lastUpdatedMillis = stock.lastUpdatedMillis,
                ageMillis = ageMs,
                isEligibleForPriceAlert = true,
                isEligibleForScreenerAlert = true,
                reason = "Verified exchange timestamp within live window"
            )
            ageMs <= delayedMaxAgeMs -> StockFreshnessAssessment(
                symbol = sym,
                status = FeedFreshnessStatus.DELAYED,
                timestampSource = QuoteTimestampSource.EXCHANGE,
                exchangeTimestampMillis = stock.exchangeTimestampMillis,
                fetchedAtMillis = stock.fetchedAtMillis,
                lastUpdatedMillis = stock.lastUpdatedMillis,
                ageMillis = ageMs,
                isEligibleForPriceAlert = false,
                isEligibleForScreenerAlert = true,
                reason = "Exchange timestamp older than live threshold but within delayed window"
            )
            else -> StockFreshnessAssessment(
                symbol = sym,
                status = FeedFreshnessStatus.STALE,
                timestampSource = QuoteTimestampSource.EXCHANGE,
                exchangeTimestampMillis = stock.exchangeTimestampMillis,
                fetchedAtMillis = stock.fetchedAtMillis,
                lastUpdatedMillis = stock.lastUpdatedMillis,
                ageMillis = ageMs,
                isEligibleForPriceAlert = false,
                isEligibleForScreenerAlert = false,
                reason = "Exchange timestamp exceeded delayed freshness limit"
            )
        }
    }

    fun evaluateBatch(
        stocks: Collection<IntradayStock>,
        nowMillis: Long,
        marketOpen: Boolean,
        liveMaxAgeMs: Long = DEFAULT_LIVE_ALERT_MAX_AGE_MS,
        delayedMaxAgeMs: Long = DEFAULT_DELAYED_MAX_AGE_MS
    ): Map<String, StockFreshnessAssessment> {
        if (stocks.isEmpty()) return emptyMap()
        val out = LinkedHashMap<String, StockFreshnessAssessment>(stocks.size * 2)
        for (stock in stocks) {
            val assessment = evaluateStock(stock, nowMillis, marketOpen, liveMaxAgeMs, delayedMaxAgeMs)
            if (assessment.symbol.isNotEmpty()) {
                out[assessment.symbol] = assessment
            }
        }
        return out
    }
}

data class HubScreenerAlertEvent(
    val screenerId: String,
    val screenerName: String,
    val newStocks: List<IntradayStock>,
    val detectedAtMillis: Long
)

data class FeedStatusSnapshot(
    val status: FeedFreshnessStatus = FeedFreshnessStatus.CLOSED,
    val fetchedAtMillis: Long = 0L,
    val exchangeTimestampMillis: Long = 0L,
    val chartinkScanTimestampMillis: Long = 0L,
    val hasFetchFailed: Boolean = false,
    val liveCount: Int = 0,
    val delayedCount: Int = 0,
    val staleCount: Int = 0,
    val unverifiedCount: Int = 0
)

/**
 * Single atomic live snapshot emitted simultaneously across ALL tabs via [QuoteHub.sharedLiveQuotes].
 * Carries live quote fields, recomputed `TS` (Technical Score), recomputed `VG %` (Volume Gainer %),
 * and the patched latest intraday candle tail so Price, TS, VG%, and Charts move together on the
 * exact same frame.
 */
data class LiveQuoteSnapshot(
    val symbol: String,
    val ticker: String,
    val ltp: Double,
    val changePct: Double,
    val volume: Long,
    val dayHigh: Double,
    val dayLow: Double,
    val exchangeTimestampMillis: Long,
    val fetchedAtMillis: Long,
    val tsScore: Int?,
    val tsRating: ScoreRating?,
    val vgPct: Double?,
    val vgScore: Int?,
    val latestIntradayCandle: OhlcCandle?
)

class QuoteHub(
    private val appContext: Context,
    private val marketRepository: MarketRepository,
    private val prefsRepository: UserPreferencesRepository,
    private val scope: CoroutineScope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + kotlinx.coroutines.CoroutineExceptionHandler { _, t ->
            Log.w(TAG, "QuoteHub scope error: ${t.message}")
        }
    )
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
    val quotesFlow: StateFlow<Map<String, IntradayStock>> get() = quotes
    val liveQuotes: StateFlow<Map<String, LiveQuoteSnapshot>> get() = sharedLiveQuotes

    private val _isBackgroundServiceActive = MutableStateFlow(false)
    private val _newStockAlertEvents = MutableSharedFlow<HubScreenerAlertEvent>(extraBufferCapacity = 32)
    val newStockAlertEvents: SharedFlow<HubScreenerAlertEvent> = _newStockAlertEvents.asSharedFlow()

    private val evalScope = CoroutineScope(
        SupervisorJob() + Dispatchers.Default + kotlinx.coroutines.CoroutineExceptionHandler { _, t ->
            Log.w(TAG, "QuoteHub eval error: ${t.message}")
        }
    )
    private val evalMutex = Mutex()
    private val priceAlertCooldownMap = ConcurrentHashMap<String, Long>()

    @Volatile
    private var latestScreenerAlertIds: Set<String> = emptySet()
    @Volatile
    private var latestSavedScreeners: List<SavedScreener> = emptyList()
    @Volatile
    private var latestBuiltInConfigs: Map<GrowwScreenerTab, SavedScreener> = emptyMap()
    @Volatile
    private var latestDeletedBuiltInTabs: Set<GrowwScreenerTab> = emptySet()
    @Volatile
    private var latestActivePriceAlerts: List<StockPriceAlert> = emptyList()
    @Volatile
    private var latestEligibleScreenerSymbols: Set<String> = emptySet()
    @Volatile
    private var latestScreenerMatchNamesBySymbol: Map<String, List<String>> = emptyMap()
    @Volatile
    private var lastTechnicalAlertEvalMillis: Long = 0L
    @Volatile
    private var lastBgDiscoverySweepMillis: Long = 0L
    @Volatile
    private var consecutivePollFailures: Int = 0
    @Volatile
    private var isPowerConstrainedBg: Boolean = false
    @Volatile
    private var isOfflineBg: Boolean = false

    fun setBackgroundServiceActive(active: Boolean) {
        if (_isBackgroundServiceActive.value != active) {
            _isBackgroundServiceActive.value = active
            if (active) wakeSignal.trySend(Unit)
        }
        publishMonitorStatus()
    }

    fun updateBackgroundConditions(
        isOffline: Boolean,
        isPowerConstrained: Boolean
    ) {
        val recovered = isOfflineBg && !isOffline
        isOfflineBg = isOffline
        isPowerConstrainedBg = isPowerConstrained
        if (recovered) {
            consecutivePollFailures = 0
            wakeSignal.trySend(Unit)
        }
        publishMonitorStatus()
    }

    fun triggerImmediateRecoveryPoll() {
        isOfflineBg = false
        consecutivePollFailures = 0
        lastBackgroundAlertPollMillis = 0L
        wakeSignal.trySend(Unit)
        publishMonitorStatus()
    }

    fun getArmedScreenerCount(): Int = latestScreenerAlertIds.size

    fun getEligibleScreenerSymbolCount(): Int = latestEligibleScreenerSymbols.size

    private fun computeActiveBackoffSeconds(
        screenInteractive: Boolean,
        powerConstrained: Boolean,
        failures: Int
    ): Int {
        val baseSec = when {
            powerConstrained -> (BACKGROUND_POWER_SAVE_POLL_MS / 1000L).toInt()
            !screenInteractive -> (BACKGROUND_SCREEN_OFF_POLL_MS / 1000L).toInt()
            else -> (BACKGROUND_SCREEN_ON_POLL_MS / 1000L).toInt()
        }
        if (failures <= 0) return baseSec
        val backoff = when (failures) {
            1 -> maxOf(baseSec, 10)
            2 -> maxOf(baseSec, 20)
            3 -> maxOf(baseSec, 40)
            else -> 60
        }
        return backoff.coerceAtMost(60)
    }

    private fun publishMonitorStatus(nowMillis: Long = System.currentTimeMillis()) {
        val screenOn = GrowApplication.isScreenInteractive()
        val armedCount = latestScreenerAlertIds.size
        val eligibleCount = latestEligibleScreenerSymbols.size
        val marketOpen = MarketHoursUtil.isIndianMarketOpen(nowMillis)
        val pausedByUser = BackgroundAlertMonitorStore.isUserPaused(appContext)
        val cadenceSec = computeActiveBackoffSeconds(
            screenInteractive = screenOn,
            powerConstrained = isPowerConstrainedBg,
            failures = consecutivePollFailures
        )
        val techSec = if (screenOn && !isPowerConstrainedBg) {
            (TECHNICAL_ALERT_SCREEN_ON_MS / 1000L).toInt()
        } else {
            (TECHNICAL_ALERT_SCREEN_OFF_MS / 1000L).toInt()
        }
        val prev = BackgroundAlertMonitorStore.state.value
        val resolvedStatus = when {
            armedCount == 0 -> AlertMonitorStatus.PAUSED_NO_ALERT_SCREENERS
            pausedByUser -> AlertMonitorStatus.PAUSED_BY_USER
            !marketOpen -> AlertMonitorStatus.PAUSED_MARKET_CLOSED
            offlineFlag || isOfflineBg -> AlertMonitorStatus.OFFLINE_WAITING
            prev.status == AlertMonitorStatus.LIMITED_OS_TIMEOUT &&
                BackgroundAlertMonitorStore.hasFgsTimedOutToday(appContext) ->
                AlertMonitorStatus.LIMITED_OS_TIMEOUT
            consecutivePollFailures > 0 -> AlertMonitorStatus.RECONNECTING_BACKOFF
            isPowerConstrainedBg -> AlertMonitorStatus.DEGRADED_BATTERY_SAVER
            else -> AlertMonitorStatus.ACTIVE
        }
        val limitation = when (resolvedStatus) {
            AlertMonitorStatus.PAUSED_NO_ALERT_SCREENERS ->
                "Turn Alert mode ON for any Stock Screener to monitor its stocks."
            AlertMonitorStatus.PAUSED_BY_USER ->
                "Paused by you. Resume anytime during market hours."
            AlertMonitorStatus.PAUSED_MARKET_CLOSED ->
                "Market closed. Auto-resumes during NSE/BSE session (${MarketHoursUtil.evaluateMarketSession(nowMillis).nextOpenDescription})."
            AlertMonitorStatus.OFFLINE_WAITING ->
                "No internet connection. Waiting to auto-resume."
            AlertMonitorStatus.RECONNECTING_BACKOFF ->
                "Connection issue. Retrying every ${cadenceSec}s (attempt ${consecutivePollFailures})."
            AlertMonitorStatus.DEGRADED_BATTERY_SAVER ->
                "Battery Saver or low battery active. Slowed to ${cadenceSec}s checks."
            AlertMonitorStatus.LIMITED_OS_TIMEOUT -> prev.limitationReason
            else -> null
        }
        BackgroundAlertMonitorStore.updateState { current ->
            current.copy(
                status = resolvedStatus,
                armedScreenerCount = armedCount,
                eligibleSymbolCount = eligibleCount,
                currentCadenceSeconds = cadenceSec,
                technicalCadenceSeconds = techSec,
                isPausedByUser = pausedByUser,
                isScreenInteractive = screenOn,
                isServiceRunning = _isBackgroundServiceActive.value,
                limitationReason = limitation
            )
        }
    }

    private val _lastPollMillis = MutableStateFlow(0L)
    val lastPollMillis: StateFlow<Long> = _lastPollMillis.asStateFlow()

    private val _lastFetchedAtMillis = MutableStateFlow(0L)
    val lastFetchedAtMillis: StateFlow<Long> = _lastFetchedAtMillis.asStateFlow()

    private val _lastExchangeTimestampMillis = MutableStateFlow(0L)
    val lastExchangeTimestampMillis: StateFlow<Long> = _lastExchangeTimestampMillis.asStateFlow()

    // Track Chartink DOM scan timestamps strictly separate from independent live quote exchange timestamps.
    private val _lastChartinkScanTimestampMillis = MutableStateFlow(0L)
    val lastChartinkScanTimestampMillis: StateFlow<Long> = _lastChartinkScanTimestampMillis.asStateFlow()

    private val _stockFreshnessBySymbol = MutableStateFlow<Map<String, StockFreshnessAssessment>>(emptyMap())
    val stockFreshnessBySymbol: StateFlow<Map<String, StockFreshnessAssessment>> = _stockFreshnessBySymbol.asStateFlow()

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
            val isChartink = ticks.any { it.source.contains("chartink", ignoreCase = true) }
            if (isChartink) {
                // Keep Chartink scan time strictly separate from independent live quote exchange timestamps.
                val scanTs = ticks.maxOfOrNull { it.timestampMillis }?.takeIf { it > 0L } ?: now
                if (scanTs > _lastChartinkScanTimestampMillis.value) {
                    _lastChartinkScanTimestampMillis.value = scanTs
                }
                refreshFeedStatus(now)
            } else {
                val maxTickTs = ticks.maxOfOrNull { it.timestampMillis }?.takeIf { it > 0L } ?: 0L
                notifyExternalPollResult(
                    updatedCount = updated,
                    exchangeTimestampMillis = maxTickTs,
                    fetchedAtMillis = now
                )
            }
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
    private var screenerPoolSymbols: Set<String> = emptySet()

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

    @Volatile
    private var dataSaverEnabled: Boolean = false
    private val _dataSaverState = MutableStateFlow(false)
    val dataSaverState: StateFlow<Boolean> = _dataSaverState.asStateFlow()

    @Volatile
    private var lastUniverseSweepCompletedMillis: Long = 0L

    @Volatile
    private var lastBackgroundAlertPollMillis: Long = 0L

    private val wakeSignal = Channel<Unit>(Channel.CONFLATED)
    private val inFlightPolls = ConcurrentHashMap<String, CompletableDeferred<Int>>()
    private val lastWidgetPushMillis = AtomicLong(0L)
    @Volatile
    private var lastWidgetPriceSignature: String = ""
    private var pollingJob: Job? = null
    private var universeSweepJob: Job? = null

    fun start() {
        if (!started.compareAndSet(false, true)) return
        sharedInstance = this
        BackgroundAlertMonitorStore.hydrateIfNeeded(appContext)
        dataSaverEnabled = prefsRepository.getCachedDataSaverEnabledSync()
        _dataSaverState.value = dataSaverEnabled
        VolumeGainerEngine.initIfNeeded(appContext)
        // Bind TechnicalScoreHub & VolumeGainerEngine directly to quotesFlow on Dispatchers.Default
        // with conflate() + lightweight throttle so UI updates reactively without frame drops.
        TechnicalScoreHub.bindToQuotesFlow(quotes)
        VolumeGainerEngine.bindToQuotesFlow(quotes)

        // Observe Data Saver preference (default ON)
        scope.launch {
            prefsRepository.dataSaverEnabled
                .catch { err -> if (err is CancellationException) throw err }
                .collect { enabled ->
                    val changed = dataSaverEnabled != enabled
                    dataSaverEnabled = enabled
                    _dataSaverState.value = enabled
                    if (changed) wakeSignal.trySend(Unit)
                }
        }

        // Budget guard: auto-switch to Data Saver when hourly wire bytes exceed 40 MB
        scope.launch {
            DataUsageTracker.budgetExceededEvents
                .collect {
                    if (!dataSaverEnabled) {
                        dataSaverEnabled = true
                        _dataSaverState.value = true
                        runCatching { prefsRepository.saveDataSaverEnabled(true) }
                        wakeSignal.trySend(Unit)
                    }
                }
        }

        // Mirror MarketRepository stock stream into QuoteHub's immutable fast-lookup StateFlow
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
                    _quotes.value = Collections.unmodifiableMap(map)
                    if (_sharedLiveQuotes.value.isEmpty() && map.isNotEmpty()) {
                        seedLiveSnapshotsFromStocks(map.values)
                    }
                    val nowEval = System.currentTimeMillis()
                    val marketOpenEval = MarketHoursUtil.isIndianMarketOpen(nowEval)
                    val freshnessMap = QuoteFreshnessEvaluator.evaluateBatch(
                        stocks = map.values,
                        nowMillis = nowEval,
                        marketOpen = marketOpenEval
                    )
                    _stockFreshnessBySymbol.value = Collections.unmodifiableMap(freshnessMap)
                    if (maxExchangeTs > _lastExchangeTimestampMillis.value) {
                        _lastExchangeTimestampMillis.value = maxExchangeTs
                    }
                    // Seed initial fetchedAt only when we haven't completed a live poll yet and at least one
                    // quote carries a real non-cache fetch timestamp (never treats cached rows as live).
                    if (_lastFetchedAtMillis.value == 0L && maxFetchedTs > 0L) {
                        val hasNonCacheWithFetch = map.values.any { !it.isFromCache && it.fetchedAtMillis > 0L }
                        if (hasNonCacheWithFetch) {
                            _lastFetchedAtMillis.value = maxFetchedTs
                        }
                    }
                    refreshFeedStatus(nowEval)
                    if (wasEmpty) {
                        wasEmpty = false
                        if (_lastPollMillis.value == 0L) {
                            wakeSignal.trySend(Unit)
                        }
                    }
                    maybePushForegroundWidgetUpdate(map)
                }
        }

        // Observe screener alert configs continuously at the app level so alerts fire on EVERY tab
        // (and in the background when Live Background Sync FGS is running).
        scope.launch {
            prefsRepository.screenerAlertIds
                .catch { err -> if (err is CancellationException) throw err }
                .collect { ids ->
                    latestScreenerAlertIds = ids
                    if (ids.isEmpty()) {
                        latestEligibleScreenerSymbols = emptySet()
                        latestScreenerMatchNamesBySymbol = emptyMap()
                    }
                    publishMonitorStatus()
                }
        }
        scope.launch {
            prefsRepository.savedScreeners
                .catch { err -> if (err is CancellationException) throw err }
                .collect { latestSavedScreeners = it }
        }
        scope.launch {
            prefsRepository.builtInScreenerConfigs
                .catch { err -> if (err is CancellationException) throw err }
                .collect { latestBuiltInConfigs = it }
        }
        scope.launch {
            prefsRepository.deletedBuiltInTabs
                .catch { err -> if (err is CancellationException) throw err }
                .collect { latestDeletedBuiltInTabs = it }
        }

        // Continuous zero-delay screener & price alert evaluation on Dispatchers.Default
        evalScope.launch {
            quotes
                .collect { quotesMap ->
                    if (quotesMap.isEmpty()) return@collect
                    try {
                        evaluateArmedScreenersAndPriceAlerts(quotesMap.values.toList())
                    } catch (e: CancellationException) {
                        throw e
                    } catch (t: Throwable) {
                        Log.w(TAG, "Alert evaluation failed safely: ${t.message}")
                    }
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
                    val tickDelay = if (MarketHoursUtil.isIndianMarketOpen()) {
                        1_000L
                    } else {
                        CLOSED_MARKET_FRESHNESS_TICK_MS
                    }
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
                    latestActivePriceAlerts = alerts.filter { it.isEnabled && !it.isTriggered }
                    latestPriceAlertSymbols = latestActivePriceAlerts.asSequence()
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

        // App-level polling gate: stays active when foregrounded (screen on) OR while the opt-in
        // Live Background Sync foreground service is keeping the process alive during market hours.
        val hubPollingAllowedFlow = combine(
            GrowApplication.isActivePollingAllowedFlow,
            _isBackgroundServiceActive
        ) { fgAllowed, fgsActive ->
            fgAllowed || fgsActive
        }

        // TIER 1 — Priority Fast Lane (every 1.8s during market hours, adaptive in background FGS).
        // Never cancelled by tab switches; switching tabs only changes which view observes quotesFlow.
        pollingJob = scope.launch {
            hubPollingAllowedFlow
                .collectLatest { pollingAllowed ->
                    if (!pollingAllowed) return@collectLatest
                    // On resume: emit cached StateFlow immediately and only fire an immediate
                    // silent refresh when fetchedAt > 10s old (or never fetched yet).
                    val resumeAge = System.currentTimeMillis() - _lastFetchedAtMillis.value
                    if (GrowApplication.isActivePollingAllowed() &&
                        _lastFetchedAtMillis.value > 0L &&
                        resumeAge in 0L..TAB_RESUME_REFRESH_THRESHOLD_MS
                    ) {
                        withTimeoutOrNull(TAB_RESUME_REFRESH_THRESHOLD_MS - resumeAge) {
                            wakeSignal.receive()
                        }
                    }
                    while (isActive) {
                        val now = System.currentTimeMillis()
                        val marketOpen = MarketHoursUtil.isIndianMarketOpen(now)
                        val isBgOnly = !GrowApplication.isActivePollingAllowed()
                        val hasArmedScreeners = latestScreenerAlertIds.isNotEmpty()
                        val userPaused = BackgroundAlertMonitorStore.isUserPaused(appContext)
                        val eligibleSymbols = latestEligibleScreenerSymbols
                        val unionSymbols = if (isBgOnly) {
                            eligibleSymbols.take(MAX_TRACKED_UNION_SYMBOLS).toSet()
                        } else {
                            buildTrackedSymbolUnion()
                        }

                        val screenOnNow = GrowApplication.isScreenInteractive()
                        val bgMinIntervalMs = computeActiveBackoffSeconds(
                            screenInteractive = screenOnNow,
                            powerConstrained = isPowerConstrainedBg,
                            failures = consecutivePollFailures
                        ) * 1000L

                        val bgElapsedOk = !isBgOnly ||
                            lastBackgroundAlertPollMillis == 0L ||
                            (now - lastBackgroundAlertPollMillis) >= bgMinIntervalMs

                        // Lightweight screener-discovery sweep in background when screeners are ON
                        // so newly qualifying stocks enter the strict allow-list without full 10s sweeps.
                        val discoveryIntervalMs = if (screenOnNow && !isPowerConstrainedBg) {
                            BG_DISCOVERY_SWEEP_SCREEN_ON_MS
                        } else {
                            BG_DISCOVERY_SWEEP_SCREEN_OFF_MS
                        }
                        val shouldDiscoverBg = isBgOnly &&
                            marketOpen &&
                            !userPaused &&
                            !offlineFlag &&
                            !isOfflineBg &&
                            hasArmedScreeners &&
                            (lastBgDiscoverySweepMillis == 0L || (now - lastBgDiscoverySweepMillis) >= discoveryIntervalMs)
                        if (shouldDiscoverBg) {
                            lastBgDiscoverySweepMillis = now
                            runCatching {
                                marketRepository.refreshMarket(
                                    timeframe = activeTimeframe,
                                    liveQuoteOnly = true,
                                    priorityQuoteOnly = false,
                                    prioritySymbols = eligibleSymbols
                                )
                            }.onFailure { err ->
                                if (err is CancellationException) throw err
                                Log.w(TAG, "BG discovery sweep error: ${err.message}")
                            }
                        }

                        val shouldPollNow = autoLiveEnabled &&
                            !offlineFlag &&
                            !isOfflineBg &&
                            unionSymbols.isNotEmpty() &&
                            (marketOpen || afterHoursAutoEnabled || _lastPollMillis.value == 0L) &&
                            (!isBgOnly || (hasArmedScreeners && !userPaused && bgElapsedOk))

                        if (shouldPollNow) {
                            if (isBgOnly) {
                                lastBackgroundAlertPollMillis = now
                            }
                            runCatching {
                                val updated = pollDeduplicated(
                                    symbols = unionSymbols,
                                    timeframe = activeTimeframe,
                                    forceRefresh = false
                                )
                                if (updated > 0) {
                                    consecutivePollFailures = 0
                                } else if (marketOpen) {
                                    consecutivePollFailures = (consecutivePollFailures + 1).coerceAtMost(6)
                                }
                                publishMonitorStatus(System.currentTimeMillis())
                            }.onFailure { err ->
                                if (err is CancellationException) throw err
                                consecutivePollFailures = (consecutivePollFailures + 1).coerceAtMost(6)
                                _lastFetchFailed.value = true
                                refreshFeedStatus()
                                publishMonitorStatus(System.currentTimeMillis())
                                Log.w(TAG, "MarketDataHub fast-lane poll error: ${err.message}")
                            }
                        }

                        // Keep Sectors & Broad Indices heatmap live only when foregrounded & not in Data Saver
                        val minIndicesInterval = if (marketOpen) INDICES_OPEN_POLL_MS else INDICES_CLOSED_POLL_MS
                        val shouldPollIndices = !isBgOnly &&
                            !dataSaverEnabled &&
                            autoLiveEnabled &&
                            !offlineFlag &&
                            (marketOpen || afterHoursAutoEnabled || lastIndicesPollMillis.get() == 0L) &&
                            (lastIndicesPollMillis.get() == 0L ||
                                (now - lastIndicesPollMillis.get()) >= minIndicesInterval)
                        if (shouldPollIndices) {
                            lastIndicesPollMillis.set(now)
                            scope.launch {
                                runCatching { refreshAllIndices() }
                            }
                        }

                        val marketStillOpen = MarketHoursUtil.isIndianMarketOpen()
                        if (!marketStillOpen && !afterHoursAutoEnabled &&
                            com.example.service.LiveMarketForegroundService.isRunning()
                        ) {
                            com.example.service.LiveMarketServiceController.stop(appContext)
                        }
                        val nextDelayMs = if (!marketStillOpen && !afterHoursAutoEnabled) {
                            MarketHoursUtil.millisUntilNextSessionOpen(
                                nowMillis = System.currentTimeMillis(),
                                maxDelayMs = CLOSED_MARKET_POLL_MS
                            )
                        } else {
                            computeNextDelayMillis(
                                marketOpen = marketStillOpen,
                                afterHoursEnabled = afterHoursAutoEnabled,
                                isBackgroundOnly = isBgOnly,
                                screenInteractive = GrowApplication.isScreenInteractive(),
                                dataSaverEnabled = dataSaverEnabled,
                                powerConstrained = isPowerConstrainedBg,
                                consecutiveFailures = consecutivePollFailures,
                                isPortfolioTabActive = activeTab == ActiveTab.PORTFOLIO
                            )
                        }
                        withTimeoutOrNull(nextDelayMs) {
                            wakeSignal.receive()
                        }
                    }
                }
        }

        // TIER 2 — Universe Sweep Lane:
        // Strictly Screener-tab visible + foreground + market open + Data Saver OFF, every 90s,
        // skipping any symbol refreshed < 30s ago. Never runs in background or Data Saver mode.
        universeSweepJob = scope.launch {
            GrowApplication.isActivePollingAllowedFlow
                .collectLatest { isForeground ->
                    if (!isForeground) return@collectLatest
                    while (isActive) {
                        val now = System.currentTimeMillis()
                        val marketOpen = MarketHoursUtil.isIndianMarketOpen(now)
                        val isScreenerVisible = activeTab == ActiveTab.SCREENER
                        val sinceLastSweep = now - lastUniverseSweepCompletedMillis
                        val shouldSweep = autoLiveEnabled &&
                            !offlineFlag &&
                            !dataSaverEnabled &&
                            isScreenerVisible &&
                            marketOpen &&
                            (lastUniverseSweepCompletedMillis == 0L || sinceLastSweep >= UNIVERSE_SWEEP_OPEN_MS)

                        if (shouldSweep) {
                            runCatching {
                                val cutoffMillis = now - UNIVERSE_SWEEP_FRESH_SKIP_MS
                                val recentlyRefreshed = _quotes.value.values.asSequence()
                                    .filter { !it.isFromCache && it.lastUpdatedMillis >= cutoffMillis }
                                    .map { it.metadata.symbol }
                                    .toSet()
                                val res = marketRepository.refreshMarket(
                                    timeframe = activeTimeframe,
                                    liveQuoteOnly = true,
                                    priorityQuoteOnly = false,
                                    prioritySymbols = buildTrackedSymbolUnion() - recentlyRefreshed
                                )
                                val doneAt = System.currentTimeMillis()
                                lastUniverseSweepCompletedMillis = doneAt
                                if (res is MarketSyncResult.LiveSuccess) {
                                    _lastPollMillis.value = doneAt
                                    _lastFetchedAtMillis.value = doneAt
                                    _lastFetchFailed.value = false
                                    val latestExTs = marketRepository.getLatestExchangeTimestampMillis()
                                    if (latestExTs > _lastExchangeTimestampMillis.value) {
                                        _lastExchangeTimestampMillis.value = latestExTs
                                    }
                                    refreshFeedStatus(doneAt)
                                }
                            }.onFailure { err ->
                                if (err is CancellationException) throw err
                                Log.w(TAG, "MarketDataHub universe sweep error: ${err.message}")
                            }
                        }

                        delay(UNIVERSE_SWEEP_CHECK_MS)
                    }
                }
        }
    }

    private suspend fun evaluateArmedScreenersAndPriceAlerts(stocks: List<IntradayStock>) {
        if (stocks.isEmpty()) return
        val nowMillis = System.currentTimeMillis()
        val marketOpen = MarketHoursUtil.isIndianMarketOpen(nowMillis)
        if (!marketOpen) return

        // Evaluate freshness independently for EVERY stock; never gate the entire list on `stocks.any { fresh }`.
        val freshnessBySym = QuoteFreshnessEvaluator.evaluateBatch(
            stocks = stocks,
            nowMillis = nowMillis,
            marketOpen = true
        )
        _stockFreshnessBySymbol.value = Collections.unmodifiableMap(freshnessBySym)
        val screenerEligibleStocks = stocks.filter { stock ->
            freshnessBySym[stock.metadata.symbol.trim().uppercase(Locale.US)]?.isEligibleForScreenerAlert == true
        }
        val priceAlertEligibleStocks = stocks.filter { stock ->
            freshnessBySym[stock.metadata.symbol.trim().uppercase(Locale.US)]?.isEligibleForPriceAlert == true
        }
        if (screenerEligibleStocks.isEmpty() && priceAlertEligibleStocks.isEmpty()) return

        val alertIds = latestScreenerAlertIds
        if (alertIds.isEmpty()) {
            latestEligibleScreenerSymbols = emptySet()
            latestScreenerMatchNamesBySymbol = emptyMap()
            publishMonitorStatus(nowMillis)
            return
        }
        val activePriceAlerts = latestActivePriceAlerts

        evalMutex.withLock {
            // 1. Evaluate armed built-in & custom screeners — strict single allow-list gate
            val deletedBuiltIns = latestDeletedBuiltInTabs
            val builtInConfigs = latestBuiltInConfigs
            val savedScreeners = latestSavedScreeners
            val monitoredTargets = buildList<Pair<String, Pair<String, ScreenerCriteria>>> {
                for (tab in GrowwScreenerTab.entries) {
                    if (tab in deletedBuiltIns) continue
                    val builtInId = ScreenerNewStockAlertTracker.builtInAlertId(tab)
                    if (builtInId in alertIds) {
                        val cfg = builtInConfigs[tab]
                        val name = cfg?.name?.trim()?.takeIf { it.isNotEmpty() } ?: tab.label
                        val criteria = cfg?.toCriteria() ?: defaultCriteriaForTab(tab)
                        add(builtInId to (name to criteria))
                    }
                }
                for (saved in savedScreeners) {
                    if (!saved.isDeleted &&
                        !com.example.domain.indicator.isMasterQualityScreener(saved) &&
                        saved.id in alertIds
                    ) {
                        add(saved.id to (saved.name to saved.toCriteria()))
                    }
                }
            }

            if (monitoredTargets.isEmpty()) {
                latestEligibleScreenerSymbols = emptySet()
                latestScreenerMatchNamesBySymbol = emptyMap()
                publishMonitorStatus(nowMillis)
                return@withLock
            }

            val universeStocks = stocks.filter { MarketRepository.isInScreenerUniverse(it) }
            val seenBaselines = runCatching {
                prefsRepository.screenerAlertSeenBaselines.first()
            }.getOrElse { emptyMap() }.toMutableMap()
            var baselinesChanged = false
            val watchlistAdditions = ArrayList<NewDetectedStockEntry>()
            val historyAdditions = ArrayList<NewStockAlertNotificationItem>()
            val eventsToEmit = ArrayList<HubScreenerAlertEvent>()
            val eligibleSymbolsBuilder = LinkedHashSet<String>()
            val screenerNamesBySymBuilder = HashMap<String, MutableList<String>>()

            val needsMasterPool = monitoredTargets.any { (id, nameAndCriteria) ->
                id != com.example.domain.indicator.MASTER_QUALITY_SCREENER_ID &&
                    nameAndCriteria.second.basePoolMode == com.example.domain.model.ScreenerBasePool.MASTER_QUALITY
            }
            val masterQualityMap = if (needsMasterPool) {
                runCatching {
                    GrowApplication.from(appContext)
                        ?.masterQualityRepository
                        ?.getActiveBySymbolMap()
                }.getOrNull().orEmpty()
            } else {
                emptyMap()
            }
            val masterQualityEvalPool = if (needsMasterPool && masterQualityMap.isNotEmpty()) {
                MasterQualityRepository.filterAndOverlayCachedFundamentals(stocks, masterQualityMap)
            } else {
                emptyList()
            }
            for ((screenerId, nameAndCriteria) in monitoredTargets) {
                val (screenerName, criteria) = nameAndCriteria
                val evalPool = when {
                    screenerId != com.example.domain.indicator.MASTER_QUALITY_SCREENER_ID &&
                        criteria.basePoolMode == com.example.domain.model.ScreenerBasePool.MASTER_QUALITY -> {
                        masterQualityEvalPool.filter {
                            freshnessBySym[it.metadata.symbol.trim().uppercase(Locale.US)]?.isEligibleForScreenerAlert == true
                        }
                    }
                    criteria.marketCapMin == MarketCapMinFilter.ALL -> screenerEligibleStocks
                    else -> screenerEligibleStocks.filter { MarketRepository.isInScreenerUniverse(it) }
                }
                val matches = runCatching {
                    ScreenerEvaluator.filterAndSort(evalPool, criteria, alreadyDeduplicated = true)
                }.getOrElse { emptyList() }
                for (m in matches) {
                    val symUpper = m.metadata.symbol.trim().uppercase(Locale.US)
                    if (symUpper.isNotEmpty()) {
                        eligibleSymbolsBuilder.add(symUpper)
                        val list = screenerNamesBySymBuilder.getOrPut(symUpper) { ArrayList(2) }
                        if (screenerName !in list) list.add(screenerName)
                    }
                }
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
                if (diff.newMatches.isNotEmpty()) {
                    val freshNotifiable = diff.newMatches.filter { stock ->
                        val symUpper = stock.metadata.symbol.trim().uppercase(Locale.US)
                        val dedupKey = "scr_new|$screenerId|$symUpper"
                        ScreenerAlertNotifier.canNotifySymbolForScreener(screenerId, stock.metadata.symbol, nowMillis) &&
                            BackgroundAlertMonitorStore.canFireAndMark(
                                context = appContext,
                                alertKey = dedupKey,
                                cooldownMs = ScreenerAlertNotifier.SYMBOL_SCREENER_COOLDOWN_MS,
                                oncePerIstDay = false,
                                nowMillis = nowMillis
                            )
                    }
                    if (freshNotifiable.isNotEmpty()) {
                        watchlistAdditions.addAll(
                            ScreenerNewStockAlertTracker.toDetectedWatchlistEntries(
                                screenerId = screenerId,
                                screenerName = screenerName,
                                newStocks = freshNotifiable,
                                detectedAtMillis = nowMillis
                            )
                        )
                        historyAdditions.addAll(
                            ScreenerNewStockAlertTracker.toNotificationHistoryItems(
                                screenerId = screenerId,
                                screenerName = screenerName,
                                newStocks = freshNotifiable,
                                detectedAtMillis = nowMillis
                            )
                        )
                        eventsToEmit.add(
                            HubScreenerAlertEvent(
                                screenerId = screenerId,
                                screenerName = screenerName,
                                newStocks = freshNotifiable,
                                detectedAtMillis = nowMillis
                            )
                        )
                        val freshnessLabels = freshNotifiable.associate { s ->
                            val symU = s.metadata.symbol.trim().uppercase(Locale.US)
                            symU to (freshnessBySym[symU]?.shortAlertLabel() ?: "UNVERIFIED")
                        }
                        ScreenerAlertNotifier.showNewStockAlerts(
                            context = appContext,
                            screenerId = screenerId,
                            screenerName = screenerName,
                            newStocks = freshNotifiable,
                            detectedAtMillis = nowMillis,
                            freshnessLabelsBySymbol = freshnessLabels
                        )
                    }
                }
            }

            // Update the strict allow-list immediately
            latestEligibleScreenerSymbols = eligibleSymbolsBuilder
            latestScreenerMatchNamesBySymbol = screenerNamesBySymBuilder

            val validIds = monitoredTargets.mapTo(HashSet()) { it.first }
            if (seenBaselines.keys.retainAll(validIds)) {
                baselinesChanged = true
            }
            if (baselinesChanged) {
                runCatching { prefsRepository.saveScreenerAlertSeenBaselines(seenBaselines) }
            }

            // 2. Price Alerts — STRICTLY gated to stocks matching alert-enabled screeners
            if (activePriceAlerts.isNotEmpty() && eligibleSymbolsBuilder.isNotEmpty()) {
                val gatedAlerts = activePriceAlerts.filter {
                    it.symbol.trim().uppercase(Locale.US) in eligibleSymbolsBuilder
                }
                if (gatedAlerts.isNotEmpty()) {
                    val targetSymbols = gatedAlerts.mapTo(HashSet(gatedAlerts.size * 2)) {
                        it.symbol.trim().uppercase(Locale.US)
                    }
                    val bySymbol = HashMap<String, IntradayStock>(targetSymbols.size * 2)
                    for (stock in priceAlertEligibleStocks) {
                        val symUpper = stock.metadata.symbol.trim().uppercase(Locale.US)
                        if (symUpper in targetSymbols) {
                            bySymbol[stock.metadata.symbol] = stock
                        }
                    }
                    if (bySymbol.isNotEmpty()) {
                        val triggered = FinancialAnalysisCalculator.evaluateTriggeredAlerts(
                            alerts = gatedAlerts,
                            stocksBySymbol = bySymbol
                        ).filter { (alert, _) ->
                            val lastSent = priceAlertCooldownMap[alert.id] ?: 0L
                            (nowMillis - lastSent) >= ScreenerAlertNotifier.SYMBOL_SCREENER_COOLDOWN_MS &&
                                BackgroundAlertMonitorStore.canFireAndMark(
                                    context = appContext,
                                    alertKey = "price_tgt|${alert.id}",
                                    cooldownMs = BackgroundAlertMonitorStore.PRICE_ALERT_COOLDOWN_MS,
                                    oncePerIstDay = false,
                                    nowMillis = nowMillis
                                )
                        }
                        if (triggered.isNotEmpty()) {
                            triggered.forEach { (alert, _) -> priceAlertCooldownMap[alert.id] = nowMillis }
                            runCatching {
                                prefsRepository.markAlertsTriggered(triggered = triggered, triggeredAtMillis = nowMillis)
                            }
                            if (PriceAlertNotifier.hasNotificationPermission(appContext)) {
                                triggered.forEach { (alert, livePrice) ->
                                    val label = freshnessBySym[alert.symbol.trim().uppercase(Locale.US)]?.shortAlertLabel()
                                    PriceAlertNotifier.showAlertTriggeredNotification(
                                        context = appContext,
                                        alert = alert,
                                        livePrice = livePrice,
                                        freshnessLabel = label
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 3. Volume Breakout Alerts — strictly per-stock verified LIVE quotes only
            if (eligibleSymbolsBuilder.isNotEmpty() && priceAlertEligibleStocks.isNotEmpty()) {
                val volEvents = BackgroundAlertMonitorStore.evaluateVolumeBreakouts(
                    context = appContext,
                    stocks = priceAlertEligibleStocks,
                    eligibleScreenerNamesBySymbol = screenerNamesBySymBuilder,
                    nowMillis = nowMillis
                )
                if (volEvents.isNotEmpty()) {
                    historyAdditions.addAll(BackgroundAlertMonitorStore.volumeEventsToHistoryItems(volEvents))
                    BackgroundAlertMonitorStore.dispatchVolumeBreakoutNotifications(appContext, volEvents)
                }
            }

            // 4. Technical Level Alerts (VWAP, Support/Resistance, Daily Pivots) — strictly restricted to Portfolio holdings
            val portfolioNormSyms = latestPortfolioSymbols
                .map { MasterVolumeGainerHub.normalizeSymbol(it) }
                .filter { it.isNotEmpty() }
                .toSet()
            val techMinInterval = if (GrowApplication.isScreenInteractive() && !isPowerConstrainedBg) {
                TECHNICAL_ALERT_SCREEN_ON_MS
            } else {
                TECHNICAL_ALERT_SCREEN_OFF_MS
            }
            if (portfolioNormSyms.isNotEmpty() &&
                (lastTechnicalAlertEvalMillis == 0L || (nowMillis - lastTechnicalAlertEvalMillis) >= techMinInterval)
            ) {
                lastTechnicalAlertEvalMillis = nowMillis
                val portfolioLiveStocks = priceAlertEligibleStocks.filter {
                    MasterVolumeGainerHub.normalizeSymbol(it.metadata.symbol) in portfolioNormSyms
                }
                if (portfolioLiveStocks.isNotEmpty()) {
                    val techEvents = TechnicalLevelAlertEngine.evaluateLiveCrossovers(
                        context = appContext,
                        monitoredStocks = portfolioLiveStocks,
                        nowMillis = nowMillis
                    )
                    if (techEvents.isNotEmpty()) {
                        historyAdditions.addAll(
                            TechnicalLevelAlertEngine.toHistoryItems(techEvents).map { item ->
                                val matched = screenerNamesBySymBuilder[item.symbol.uppercase(Locale.US)].orEmpty()
                                item.copy(matchedScreenerNames = matched)
                            }
                        )
                        TechnicalLevelAlertEngine.dispatchNotifications(appContext, techEvents)
                    }
                }
            }

            // 5. Portfolio-only Stock-Specific Entry/Exit Alerts (strictly restricted to Portfolio holdings)
            val portfolioSyms = latestPortfolioSymbols
            if (portfolioSyms.isNotEmpty() && priceAlertEligibleStocks.isNotEmpty()) {
                val pfEvents = com.example.notifications.PortfolioAlertEngine.evaluateLiveStocks(
                    context = appContext,
                    portfolioSymbols = portfolioSyms,
                    stocks = priceAlertEligibleStocks,
                    nowMillis = nowMillis
                )
                if (pfEvents.isNotEmpty()) {
                    com.example.notifications.PortfolioAlertEngine.dispatchNotifications(appContext, pfEvents)
                }
            }

            if (watchlistAdditions.isNotEmpty()) {
                runCatching { prefsRepository.addNewDetectedStocks(watchlistAdditions) }
            }
            if (historyAdditions.isNotEmpty()) {
                val updatedHistory = runCatching {
                    prefsRepository.recordNewStockAlertNotifications(historyAdditions)
                }.getOrDefault(emptyList())
                val uid = com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.uid
                val syncRepo = GrowApplication.from(appContext)?.cloudSyncRepository
                if (uid != null && syncRepo != null && updatedHistory.isNotEmpty()) {
                    runCatching { syncRepo.upsertAlertHistoryEntries(uid, updatedHistory) }
                }
            }
            eventsToEmit.forEach { _newStockAlertEvents.tryEmit(it) }
            publishMonitorStatus(nowMillis)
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
        val chartinkScanTs = _lastChartinkScanTimestampMillis.value
        val failed = offlineFlag || _lastFetchFailed.value

        var liveCount = 0
        var delayedCount = 0
        var staleCount = 0
        var unverifiedCount = 0
        val assessments = _stockFreshnessBySymbol.value.values
        for (a in assessments) {
            when (a.status) {
                FeedFreshnessStatus.LIVE -> liveCount++
                FeedFreshnessStatus.DELAYED -> delayedCount++
                FeedFreshnessStatus.STALE -> staleCount++
                FeedFreshnessStatus.UNVERIFIED -> unverifiedCount++
                FeedFreshnessStatus.CLOSED -> Unit
            }
        }

        // Never classify the feed as LIVE merely because HTTP succeeded or fetchedAt is recent;
        // require a verified exchangeTimestampMillis within the live threshold (and no failure).
        val exAgeMs = if (exchangeTs > 0L) nowMillis - exchangeTs else Long.MAX_VALUE
        val status = when {
            !marketOpen -> FeedFreshnessStatus.CLOSED
            failed -> FeedFreshnessStatus.STALE
            exchangeTs <= 0L -> FeedFreshnessStatus.UNVERIFIED
            exAgeMs < -QuoteFreshnessEvaluator.FUTURE_SKEW_TOLERANCE_MS -> FeedFreshnessStatus.UNVERIFIED
            exAgeMs <= LIVE_THRESHOLD_MS -> FeedFreshnessStatus.LIVE
            exAgeMs <= QuoteFreshnessEvaluator.DEFAULT_DELAYED_MAX_AGE_MS -> FeedFreshnessStatus.DELAYED
            else -> FeedFreshnessStatus.STALE
        }
        return FeedStatusSnapshot(
            status = status,
            fetchedAtMillis = fetchedAt,
            exchangeTimestampMillis = exchangeTs,
            chartinkScanTimestampMillis = chartinkScanTs,
            hasFetchFailed = failed,
            liveCount = liveCount,
            delayedCount = delayedCount,
            staleCount = staleCount,
            unverifiedCount = unverifiedCount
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

    /**
     * Registers the active Stage-1 `Master Quality` pool symbols for low-latency Scalp/Live
     * polling when the Screener tab is open during market hours.
     */
    fun updateScreenerPoolSymbols(symbols: Collection<String>) {
        val clean = LinkedHashSet<String>(symbols.size.coerceAtMost(SCALP_POOL_MAX_SYMBOLS) * 2)
        for (raw in symbols) {
            val sym = raw.trim().uppercase(Locale.US)
            if (sym.isNotEmpty()) clean.add(sym)
            if (clean.size >= SCALP_POOL_MAX_SYMBOLS) break
        }
        val changed = clean != screenerPoolSymbols
        screenerPoolSymbols = clean
        if (changed && !dataSaverEnabled && activeTab == ActiveTab.SCREENER && MarketHoursUtil.isIndianMarketOpen()) {
            wakeSignal.trySend(Unit)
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
            val freshBatch = marketRepository.pollFastLaneQuotesBatch(
                visibleSymbols = symbols,
                timeframe = timeframe,
                forceRefresh = forceRefresh
            )
            val updated = freshBatch.size
            val now = System.currentTimeMillis()
            if (freshBatch.isNotEmpty()) {
                publishAtomicLiveBatch(freshBatch = freshBatch, timeframe = timeframe, fetchedAtMillis = now)
                _lastPollMillis.value = now
                _lastFetchedAtMillis.value = now
                _lastFetchFailed.value = false
                BackgroundAlertMonitorStore.recordSuccessfulFetch(appContext, now)
                val latestExchangeTs = maxOf(
                    marketRepository.getLatestExchangeTimestampMillis(),
                    freshBatch.maxOfOrNull { it.exchangeTimestampMillis } ?: 0L
                )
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

    private fun seedLiveSnapshotsFromStocks(stocks: Collection<IntradayStock>) {
        if (stocks.isEmpty()) return
        val tsMap = TechnicalScoreHub.scores.value
        val vgMap = VolumeGainerEngine.results.value
        val seeded = LinkedHashMap<String, LiveQuoteSnapshot>(stocks.size * 2)
        for (stock in stocks) {
            val fullSym = stock.metadata.symbol.trim().uppercase(Locale.US)
            val baseTicker = fullSym.substringAfter(':').substringBefore('.')
            if (fullSym.isEmpty()) continue
            val ts = TechnicalScoreHub.resolve(tsMap, fullSym, activeTimeframe)
                ?: TechnicalScoreHub.resolve(tsMap, fullSym, ChartTimeframe.M15)
            val vg = VolumeGainerEngine.resolve(vgMap, fullSym)
            val snap = LiveQuoteSnapshot(
                symbol = fullSym,
                ticker = baseTicker,
                ltp = stock.lastPrice,
                changePct = stock.changePercent,
                volume = stock.volume,
                dayHigh = stock.dayHigh,
                dayLow = stock.dayLow,
                exchangeTimestampMillis = stock.exchangeTimestampMillis,
                fetchedAtMillis = stock.fetchedAtMillis,
                tsScore = ts?.score ?: stock.technicals.technicalScore,
                tsRating = ts?.scoreRating ?: TechnicalIndicators.ratingForScore(stock.technicals.technicalScore),
                vgPct = vg?.prevChangePct ?: stock.volumeVsWeekAvgPercent,
                vgScore = vg?.vgScore,
                latestIntradayCandle = stock.candlesByTimeframe[activeTimeframe]?.lastOrNull()
                    ?: stock.candles.lastOrNull()
            )
            seeded[fullSym] = snap
            if (baseTicker.isNotEmpty()) seeded[baseTicker] = snap
        }
        if (seeded.isNotEmpty() && _sharedLiveQuotes.value.isEmpty()) {
            _sharedLiveQuotes.value = Collections.unmodifiableMap(seeded)
        }
    }

    /**
     * Atomically computes `TS`, `VG %`, and patched latest intraday candle for [freshBatch] on
     * [Dispatchers.Default], then emits ONE immutable map update to [_sharedLiveQuotes] and
     * patches [_quotes] simultaneously so Price, TS, VG%, and Chart tick on the exact same frame
     * across ALL tabs.
     */
    private suspend fun publishAtomicLiveBatch(
        freshBatch: List<IntradayStock>,
        timeframe: ChartTimeframe,
        fetchedAtMillis: Long
    ) = withContext(Dispatchers.Default) {
        if (freshBatch.isEmpty()) return@withContext
        val tsUpdates = runCatching {
            TechnicalScoreHub.recomputeBatchImmediate(freshBatch, forceRecompute = true)
        }.getOrDefault(emptyMap())
        runCatching {
            VolumeGainerEngine.recomputeBatchImmediate(freshBatch, forceRecompute = true)
        }
        runCatching {
            UnifiedVolumeGainerEngine.updateFromStocks(freshBatch)
        }
        runCatching {
            MasterVolumeGainerHub.updateFromStocksAsync(freshBatch)
        }
        val activeGlobalVgTf = UnifiedVolumeGainerEngine.globalTimeframe.value
        val uvgSnapshotMap = UnifiedVolumeGainerEngine.snapshots.value

        val prevSnapshots = _sharedLiveQuotes.value
        val nextSnapshots = LinkedHashMap<String, LiveQuoteSnapshot>(prevSnapshots.size + freshBatch.size * 2)
        nextSnapshots.putAll(prevSnapshots)

        val prevQuotes = _quotes.value
        val nextQuotes = LinkedHashMap<String, IntradayStock>(prevQuotes.size + freshBatch.size)
        nextQuotes.putAll(prevQuotes)

        val bucketSec = when (timeframe) {
            ChartTimeframe.M1 -> 60L
            ChartTimeframe.M5 -> 300L
            ChartTimeframe.M10 -> 600L
            ChartTimeframe.M15 -> 900L
            ChartTimeframe.M30 -> 1800L
            ChartTimeframe.H1 -> 3600L
            ChartTimeframe.D1 -> 86400L
            ChartTimeframe.W1 -> 604800L
        }
        val range52WUpdates = ArrayList<Triple<String, Double, Double>>(freshBatch.size)
        for (stock in freshBatch) {
            val fullSym = stock.metadata.symbol.trim().uppercase(Locale.US)
            val baseTicker = fullSym.substringAfter(':').substringBefore('.')
            if (fullSym.isEmpty()) continue

            val cachedCandle = marketRepository.getLatestIntradayCandle(fullSym)
                ?: stock.candlesByTimeframe[timeframe]?.lastOrNull()
                ?: stock.candles.lastOrNull()
            val patchedCandle = if (cachedCandle != null) {
                MarketRepository.patchCandlesWithLiveQuote(
                    candles = listOf(cachedCandle),
                    livePrice = stock.lastPrice,
                    liveVolume = stock.volume,
                    intervalSeconds = bucketSec,
                    nowMillis = fetchedAtMillis
                ).lastOrNull() ?: cachedCandle
            } else {
                null
            }

            val tsResult = TechnicalScoreHub.resolve(tsUpdates, fullSym, timeframe)
                ?: TechnicalScoreHub.resolve(tsUpdates, fullSym, ChartTimeframe.M15)
                ?: TechnicalScoreHub.getScore(fullSym, timeframe)
            val uvgEntry = UnifiedVolumeGainerEngine.resolve(uvgSnapshotMap, fullSym)
                ?.forTimeframe(activeGlobalVgTf)
                ?.takeIf { it.hasData }

            val resolvedTsScore = tsResult?.score ?: stock.technicals.technicalScore
            val resolvedTsRating = tsResult?.scoreRating ?: TechnicalIndicators.ratingForScore(resolvedTsScore)
            val resolvedVgPct = uvgEntry?.prevChangePct
            val resolvedVgScore = uvgEntry?.score

            val snap = LiveQuoteSnapshot(
                symbol = fullSym,
                ticker = baseTicker,
                ltp = stock.lastPrice,
                changePct = stock.changePercent,
                volume = stock.volume,
                dayHigh = stock.dayHigh,
                dayLow = stock.dayLow,
                exchangeTimestampMillis = stock.exchangeTimestampMillis,
                fetchedAtMillis = fetchedAtMillis,
                tsScore = resolvedTsScore,
                tsRating = resolvedTsRating,
                vgPct = resolvedVgPct,
                vgScore = resolvedVgScore,
                latestIntradayCandle = patchedCandle
            )
            nextSnapshots[fullSym] = snap
            if (baseTicker.isNotEmpty()) nextSnapshots[baseTicker] = snap

            val updatedStock = stock.copy(
                technicals = stock.technicals.copy(
                    technicalScore = resolvedTsScore
                ),
                volumeVsWeekAvgPercent = resolvedVgPct ?: stock.volumeVsWeekAvgPercent
            )
            nextQuotes[fullSym] = updatedStock
            if (stock.week52High > 0.0 && stock.week52Low > 0.0) {
                range52WUpdates.add(Triple(fullSym, stock.week52High, stock.week52Low))
            }
            UnifiedScoreEngine.invalidate(fullSym)
        }

        if (range52WUpdates.isNotEmpty()) {
            AtomicMarketSnapshotHub.record52WeekRangesBatch(range52WUpdates, fetchedAtMillis)
        }

        // Single atomic emission for Price + TS + VG% + latest candle tail
        _sharedLiveQuotes.value = Collections.unmodifiableMap(nextSnapshots)
        _quotes.value = Collections.unmodifiableMap(nextQuotes)
        AtomicMarketSnapshotHub.notifyDataUpdated()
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
        val isScalpScreenerFastLane = !dataSaverEnabled &&
            activeTab == ActiveTab.SCREENER &&
            GrowApplication.isActivePollingAllowed() &&
            MarketHoursUtil.isIndianMarketOpen() &&
            screenerPoolSymbols.isNotEmpty()
        if (isScalpScreenerFastLane) {
            screenerPoolSymbols.forEach { union.add(it) }
        }
        val maxLimit = if (isScalpScreenerFastLane) SCALP_POOL_MAX_SYMBOLS else MAX_TRACKED_UNION_SYMBOLS
        return if (union.size > maxLimit) {
            union.take(maxLimit).toCollection(LinkedHashSet(maxLimit))
        } else {
            union
        }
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
        // Near real-time widget push for Portfolio holdings (10s min interval on price change)
        val elapsedSincePush = now - lastPush
        if (priceSig == lastWidgetPriceSignature && elapsedSincePush < WIDGET_UNCHANGED_SKIP_MS) {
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

        @Volatile
        var sharedInstance: QuoteHub? = null

        private val _sharedLiveQuotes = MutableStateFlow<Map<String, LiveQuoteSnapshot>>(emptyMap())
        val sharedLiveQuotes: StateFlow<Map<String, LiveQuoteSnapshot>> = _sharedLiveQuotes.asStateFlow()

        fun resolveLiveSnapshot(
            map: Map<String, LiveQuoteSnapshot>,
            rawSymbol: String
        ): LiveQuoteSnapshot? {
            if (map.isEmpty() || rawSymbol.isBlank()) return null
            val clean = rawSymbol.trim().uppercase(Locale.US)
            return map[clean] ?: map[clean.substringAfter(':').substringBefore('.')]
        }

        const val FOREGROUND_OPEN_POLL_MS = 5_000L // 5s live market polling (bypasses stale TTLs)
        const val DATA_SAVER_OPEN_POLL_MS = 12_000L // 12s Saver mode polling (10–15s window)
        const val BACKGROUND_SCREEN_ON_POLL_MS = 10_000L // 10s adaptive BG poll (screen on, alert-eligible symbols only)
        const val BACKGROUND_SCREEN_OFF_POLL_MS = 30_000L // 30s adaptive BG poll (screen off, alert-eligible symbols only)
        const val BACKGROUND_POWER_SAVE_POLL_MS = 60_000L // 60s reduced cadence on Battery Saver / <15% battery
        const val BACKGROUND_ALERTS_MIN_INTERVAL_MS = BACKGROUND_SCREEN_ON_POLL_MS
        const val TECHNICAL_ALERT_SCREEN_ON_MS = 15_000L // 15s technical crossover lane (screen on)
        const val TECHNICAL_ALERT_SCREEN_OFF_MS = 30_000L // 30s technical crossover lane (screen off)
        const val BG_DISCOVERY_SWEEP_SCREEN_ON_MS = 120_000L // Lightweight screener discovery refresh (screen on)
        const val BG_DISCOVERY_SWEEP_SCREEN_OFF_MS = 300_000L // Lightweight screener discovery refresh (screen off)
        const val UNIVERSE_SWEEP_OPEN_MS = 90_000L // Screener visible + foreground + market open + Live mode only
        const val UNIVERSE_SWEEP_CHECK_MS = 15_000L
        const val UNIVERSE_SWEEP_FRESH_SKIP_MS = 30_000L
        const val UNIVERSE_SWEEP_BACKGROUND_MS = BG_DISCOVERY_SWEEP_SCREEN_OFF_MS
        const val UNIVERSE_SWEEP_SCREEN_OFF_MS = BG_DISCOVERY_SWEEP_SCREEN_OFF_MS
        const val CLOSED_MARKET_POLL_MS = 60_000L
        const val CLOSED_MARKET_FRESHNESS_TICK_MS = 5 * 60_000L
        const val INDICES_OPEN_POLL_MS = 10_000L
        const val INDICES_CLOSED_POLL_MS = 60_000L
        const val WIDGET_PUSH_MIN_INTERVAL_MS = 10_000L
        const val WIDGET_UNCHANGED_SKIP_MS = 45_000L
        const val LIVE_THRESHOLD_MS = 20_000L
        const val STALE_THRESHOLD_MS = 45_000L
        const val TAB_RESUME_REFRESH_THRESHOLD_MS = 15_000L
        const val VISIBLE_SCREENER_LIMIT = 25
        const val MAX_TRACKED_UNION_SYMBOLS = 40
        const val SCALP_POOL_MAX_SYMBOLS = 200

        internal fun computeNextDelayMillis(
            marketOpen: Boolean,
            afterHoursEnabled: Boolean,
            isBackgroundOnly: Boolean = false,
            screenInteractive: Boolean = true,
            dataSaverEnabled: Boolean = true,
            powerConstrained: Boolean = false,
            consecutiveFailures: Int = 0,
            isPortfolioTabActive: Boolean = false
        ): Long = when {
            !marketOpen && !afterHoursEnabled -> CLOSED_MARKET_POLL_MS
            isBackgroundOnly -> {
                val baseMs = when {
                    powerConstrained -> BACKGROUND_POWER_SAVE_POLL_MS
                    !screenInteractive -> BACKGROUND_SCREEN_OFF_POLL_MS
                    else -> BACKGROUND_SCREEN_ON_POLL_MS
                }
                when (consecutiveFailures) {
                    0 -> baseMs
                    1 -> maxOf(baseMs, 10_000L)
                    2 -> maxOf(baseMs, 20_000L)
                    3 -> maxOf(baseMs, 40_000L)
                    else -> 60_000L
                }
            }
            // Portfolio tab always receives unthrottled live data even when Saver mode is enabled
            isPortfolioTabActive -> FOREGROUND_OPEN_POLL_MS
            dataSaverEnabled -> DATA_SAVER_OPEN_POLL_MS
            else -> FOREGROUND_OPEN_POLL_MS
        }
    }
}
