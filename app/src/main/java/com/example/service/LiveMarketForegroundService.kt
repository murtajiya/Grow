package com.example.service

import android.Manifest
import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.BatteryManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.GrowApplication
import com.example.MainActivity
import com.example.R
import com.example.data.local.UserPreferencesRepository
import com.example.data.repository.MarketRepository
import com.example.domain.indicator.ExchangeDeduplicator
import com.example.domain.indicator.FinancialAnalysisCalculator
import com.example.domain.indicator.ScreenerCriteria
import com.example.domain.indicator.ScreenerEvaluator
import com.example.domain.indicator.defaultCriteriaForTab
import com.example.domain.indicator.toCriteria
import com.example.domain.model.GrowwScreenerTab
import com.example.domain.model.IntradayStock
import com.example.notifications.AlertMonitorSnapshot
import com.example.notifications.AlertMonitorStatus
import com.example.notifications.BackgroundAlertMonitorStore
import com.example.notifications.NewDetectedStockEntry
import com.example.notifications.NewStockAlertNotificationItem
import com.example.notifications.PriceAlertNotifier
import com.example.notifications.ScreenerAlertNotifier
import com.example.notifications.ScreenerAlertScheduler
import com.example.notifications.ScreenerNewStockAlertTracker
import com.example.notifications.TechnicalLevelAlertEngine
import com.example.util.MarketHoursUtil
import com.example.widget.PortfolioHoldingsWidgetProvider
import com.example.widget.PortfolioWidgetDataStore
import com.example.widget.PortfolioWidgetWorkScheduler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Android 13+ compatible ForegroundService (`foregroundServiceType="dataSync"`) that auto-starts
 * during NSE/BSE market hours whenever at least one Stock Screener has Alert mode ON (unless the
 * user explicitly tapped Pause).
 *
 * Tuned for Android 13 (Realme Narzo 50A / Realme UI) and Android 14 (Nothing Phone / Nothing OS),
 * with API 35+ forward-safe `onTimeout()` handling:
 * - Silent, low-importance ongoing notification (`setOnlyAlertOnce(true)`, no sound/lights/vibration).
 * - Delegates all quote polling & alert evaluation to the single shared [QuoteHub] so there are
 *   zero duplicate network calls.
 * - Live `ConnectivityManager.NetworkCallback` detects disconnects immediately and triggers an
 *   instant recovery poll when connectivity returns.
 * - Monitors ONLY stocks matching screeners with Alert mode ON.
 * - Automatically pauses outside market hours (09:00–15:30 IST, Mon–Fri, skipping holidays).
 */
class LiveMarketForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var monitorLoopJob: Job? = null
    private val oneShotRequested = AtomicBoolean(false)
    private var networkCallbackRegistered = false
    private var lastRuntimeTickMillis: Long = 0L

    @Volatile
    private var lastNotifiedKey: String = ""
    @Volatile
    private var lastNotificationUpdateMillis: Long = 0L
    private val lastWidgetPushMillis = AtomicLong(0L)
    @Volatile
    private var lastWidgetPriceSignature: String = ""

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            val hub = GrowApplication.from(applicationContext)?.marketDataHub
            hub?.updateBackgroundConditions(
                isOffline = false,
                isPowerConstrained = isPowerSaveOrLowBattery()
            )
            hub?.triggerImmediateRecoveryPoll()
            refreshPersistentNotification(force = true)
        }

        override fun onLost(network: Network) {
            if (!isNetworkConnected()) {
                GrowApplication.from(applicationContext)?.marketDataHub?.updateBackgroundConditions(
                    isOffline = true,
                    isPowerConstrained = isPowerSaveOrLowBattery()
                )
                refreshPersistentNotification(force = true)
            }
        }
    }

    override fun onCreate() {
        MarketHoursUtil.ensureIstDefaultTimeZone()
        super.onCreate()
        ensureChannel(applicationContext)
        BackgroundAlertMonitorStore.hydrateIfNeeded(applicationContext)
        registerNetworkCallback()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action ?: ACTION_START
        ensureChannel(applicationContext)
        BackgroundAlertMonitorStore.hydrateIfNeeded(applicationContext)

        if (action == ACTION_PAUSE) {
            BackgroundAlertMonitorStore.setUserPaused(applicationContext, true)
            stopServiceCleanly()
            return START_NOT_STICKY
        }

        if (action == ACTION_STOP) {
            stopServiceCleanly()
            return START_NOT_STICKY
        }

        val prefs = GrowApplication.from(applicationContext)?.prefsRepository
            ?: UserPreferencesRepository(applicationContext)

        val isOneShot = action == ACTION_SYNC_NOW
        if (isOneShot) {
            oneShotRequested.set(true)
        }

        // Respect explicit user Pause (unless this is a manual one-shot sync)
        if (!isOneShot && BackgroundAlertMonitorStore.isUserPaused(applicationContext)) {
            BackgroundAlertMonitorStore.updateState {
                it.copy(
                    status = AlertMonitorStatus.PAUSED_BY_USER,
                    isPausedByUser = true,
                    isServiceRunning = false,
                    limitationReason = "Paused by you. Resume anytime during market hours."
                )
            }
            stopServiceCleanly()
            return START_NOT_STICKY
        }

        // Android 15+ (API 35+): do not loop if today's 6h dataSync quota already timed out.
        if (!isOneShot && Build.VERSION.SDK_INT >= 35 && BackgroundAlertMonitorStore.hasFgsTimedOutToday(applicationContext)) {
            ScreenerAlertScheduler.syncSchedule(applicationContext, hasActiveAlerts = true)
            stopServiceCleanly()
            return START_NOT_STICKY
        }

        // Android 13+ (API 33+) runtime POST_NOTIFICATIONS check: gracefully degrade to WorkManager.
        if (!hasNotificationPermission(applicationContext)) {
            Log.i(TAG, "Notification permission not granted; falling back to WorkManager")
            BackgroundAlertMonitorStore.updateState {
                it.copy(
                    status = AlertMonitorStatus.LIMITED_PERMISSION_DENIED,
                    isUsingFallbackWorker = true,
                    isServiceRunning = false,
                    limitationReason = "Grant notification permission for instant background alerts."
                )
            }
            PortfolioWidgetWorkScheduler.schedulePeriodic(applicationContext)
            ScreenerAlertScheduler.enqueueExpeditedCheckIfMarketOpen(applicationContext)
            stopServiceCleanly()
            return START_NOT_STICKY
        }

        val marketOpen = MarketHoursUtil.isIndianMarketOpen()
        val initialSnapshot = BackgroundAlertMonitorStore.state.value.copy(
            status = when {
                !marketOpen -> AlertMonitorStatus.PAUSED_MARKET_CLOSED
                !isNetworkConnected() -> AlertMonitorStatus.OFFLINE_WAITING
                isPowerSaveOrLowBattery() -> AlertMonitorStatus.DEGRADED_BATTERY_SAVER
                else -> AlertMonitorStatus.ACTIVE
            },
            isBatteryOptimized = BackgroundAlertMonitorStore.isBatteryOptimizationActive(applicationContext)
        )
        startForegroundSafely(buildNotification(initialSnapshot))

        if (!marketOpen && !isOneShot) {
            BackgroundAlertMonitorStore.updateState {
                it.copy(
                    status = AlertMonitorStatus.PAUSED_MARKET_CLOSED,
                    isServiceRunning = false,
                    limitationReason = "Market closed. Auto-resumes during NSE/BSE session (${MarketHoursUtil.evaluateMarketSession().nextOpenDescription})."
                )
            }
            stopServiceCleanly()
            return START_NOT_STICKY
        }

        // Check armed alert-mode screeners quickly without blocking onStartCommand
        serviceScope.launch {
            val alertIds = runCatching { prefs.screenerAlertIds.first() }.getOrDefault(emptySet())
            if (!isOneShot && alertIds.isEmpty()) {
                BackgroundAlertMonitorStore.updateState {
                    it.copy(
                        status = AlertMonitorStatus.PAUSED_NO_ALERT_SCREENERS,
                        armedScreenerCount = 0,
                        eligibleSymbolCount = 0,
                        isServiceRunning = false,
                        limitationReason = "Turn Alert mode ON for any Stock Screener to monitor its stocks."
                    )
                }
                stopServiceCleanly()
                return@launch
            }
            ensureMonitorLoopRunning()
        }

        return if (marketOpen) START_STICKY else START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    /**
     * Android 15 (API 35+) enforces a rolling ~6-hour timeout on `dataSync` foreground services.
     * Guarded to API 35+ behavior so Android 13 (Realme Narzo 50A) and Android 14 (Nothing Phone)
     * never show irrelevant quota warnings.
     */
    override fun onTimeout(startId: Int, fgsType: Int) {
        Log.i(TAG, "dataSync FGS timeout reached; stopping cleanly and handing off to WorkManager")
        BackgroundAlertMonitorStore.markFgsTimedOutToday(applicationContext)
        PortfolioWidgetWorkScheduler.schedulePeriodic(applicationContext)
        ScreenerAlertScheduler.syncSchedule(applicationContext, hasActiveAlerts = true)
        stopServiceCleanly()
    }

    override fun onDestroy() {
        flushFgsRuntimeIfApi35()
        unregisterNetworkCallback()
        isRunningFlag.set(false)
        GrowApplication.from(applicationContext)?.marketDataHub?.setBackgroundServiceActive(false)
        BackgroundAlertMonitorStore.updateState { it.copy(isServiceRunning = false) }
        monitorLoopJob?.cancel()
        monitorLoopJob = null
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun registerNetworkCallback() {
        if (networkCallbackRegistered) return
        runCatching {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
            val req = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            cm.registerNetworkCallback(req, networkCallback)
            networkCallbackRegistered = true
        }
    }

    private fun unregisterNetworkCallback() {
        if (!networkCallbackRegistered) return
        runCatching {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            cm?.unregisterNetworkCallback(networkCallback)
        }
        networkCallbackRegistered = false
    }

    private fun startForegroundSafely(notification: Notification) {
        try {
            val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            } else {
                0
            }
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fgsType)
            isRunningFlag.set(true)
            lastRuntimeTickMillis = System.currentTimeMillis()
            GrowApplication.from(applicationContext)?.marketDataHub?.setBackgroundServiceActive(true)
            BackgroundAlertMonitorStore.updateState {
                it.copy(
                    isServiceRunning = true,
                    isUsingFallbackWorker = false
                )
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Unable to enter foreground state: ${t.message}")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && t is ForegroundServiceStartNotAllowedException) {
                BackgroundAlertMonitorStore.updateState {
                    it.copy(
                        status = AlertMonitorStatus.LIMITED_BACKGROUND_START,
                        isUsingFallbackWorker = true,
                        isServiceRunning = false,
                        limitationReason = "Android blocked background start. Open Grow to resume live 10s/30s monitoring."
                    )
                }
                ScreenerAlertScheduler.syncSchedule(applicationContext, hasActiveAlerts = true)
            }
            stopSelf()
        }
    }

    private fun flushFgsRuntimeIfApi35() {
        if (Build.VERSION.SDK_INT < 35) return
        val start = lastRuntimeTickMillis
        if (start > 0L) {
            val now = System.currentTimeMillis()
            val delta = (now - start).coerceAtLeast(0L)
            lastRuntimeTickMillis = now
            if (delta > 0L) {
                BackgroundAlertMonitorStore.addFgsRuntimeMillisIfApi35(applicationContext, delta)
            }
        }
    }

    private fun stopServiceCleanly() {
        flushFgsRuntimeIfApi35()
        unregisterNetworkCallback()
        isRunningFlag.set(false)
        GrowApplication.from(applicationContext)?.marketDataHub?.setBackgroundServiceActive(false)
        BackgroundAlertMonitorStore.updateState { it.copy(isServiceRunning = false) }
        monitorLoopJob?.cancel()
        monitorLoopJob = null
        runCatching {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        }
        stopSelf()
    }

    private fun ensureMonitorLoopRunning() {
        val current = monitorLoopJob
        if (current != null && current.isActive) return

        monitorLoopJob = serviceScope.launch {
            try {
                while (isActive) {
                    val now = System.currentTimeMillis()
                    flushFgsRuntimeIfApi35()

                    val app = GrowApplication.from(applicationContext)
                    val prefs = app?.prefsRepository ?: UserPreferencesRepository(applicationContext)
                    val alertIds = runCatching { prefs.screenerAlertIds.first() }.getOrDefault(emptySet())
                    val consumeOneShot = oneShotRequested.getAndSet(false)
                    val marketOpen = MarketHoursUtil.isIndianMarketOpen(now)

                    if (!consumeOneShot && (alertIds.isEmpty() || BackgroundAlertMonitorStore.isUserPaused(applicationContext))) {
                        stopServiceCleanly()
                        break
                    }

                    if (!marketOpen && !consumeOneShot) {
                        BackgroundAlertMonitorStore.updateState {
                            it.copy(
                                status = AlertMonitorStatus.PAUSED_MARKET_CLOSED,
                                isServiceRunning = false,
                                limitationReason = "Market closed. Auto-resumes during NSE/BSE session (${MarketHoursUtil.evaluateMarketSession(now).nextOpenDescription})."
                            )
                        }
                        stopServiceCleanly()
                        break
                    }

                    val offline = !isNetworkConnected()
                    val powerConstrained = isPowerSaveOrLowBattery() || isInDozeMode()
                    BackgroundAlertMonitorStore.refreshBatteryOptimizationState(applicationContext)

                    val hub = app?.marketDataHub
                    if (hub != null) {
                        hub.updateBackgroundConditions(
                            isOffline = offline,
                            isPowerConstrained = powerConstrained
                        )
                        // Push updated widget prices from cache while screen is interactive (zero extra HTTP)
                        if (isScreenInteractive() || consumeOneShot) {
                            runCatching {
                                val holdings = prefs.portfolioHoldings.first()
                                if (holdings.isNotEmpty()) {
                                    val repo = app.marketRepository
                                    val syms = holdings.mapTo(HashSet(holdings.size * 2)) { it.symbol.uppercase(Locale.US) }
                                    val cached = repo.getCachedStocksForSymbols(syms)
                                    if (cached.isNotEmpty()) {
                                        pushWidgetIfChanged(holdings, cached, now, force = consumeOneShot)
                                    }
                                }
                            }
                        }
                    } else if (!offline && !isInDozeMode()) {
                        // Standalone fallback only when QuoteHub isn't instantiated in-process
                        runCatching {
                            executeStandaloneScreenerGatedCycle(now, alertIds, prefs, app?.marketRepository ?: MarketRepository.getSharedInstance(applicationContext))
                        }.onFailure { err ->
                            if (err is CancellationException) throw err
                            Log.w(TAG, "Standalone alert cycle failed: ${err.message}")
                        }
                    }

                    refreshPersistentNotification(force = consumeOneShot)

                    if (!marketOpen) {
                        stopServiceCleanly()
                        break
                    }

                    val delayMs = when {
                        offline -> 15_000L
                        powerConstrained -> 30_000L
                        !isScreenInteractive() -> 30_000L
                        else -> 15_000L
                    }
                    delay(delayMs)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                Log.w(TAG, "Monitor loop terminated unexpectedly: ${t.message}")
                stopServiceCleanly()
            }
        }
    }

    private suspend fun executeStandaloneScreenerGatedCycle(
        nowMillis: Long,
        alertIds: Set<String>,
        prefs: UserPreferencesRepository,
        marketRepository: MarketRepository
    ) {
        if (alertIds.isEmpty()) return
        val savedScreeners = prefs.savedScreeners.first()
        val builtInConfigs = prefs.builtInScreenerConfigs.first()
        val deletedBuiltIns = prefs.deletedBuiltInTabs.first()
        val activePriceAlerts = prefs.priceAlerts.first().filter { it.isEnabled && !it.isTriggered }

        data class MonitoredTarget(val id: String, val name: String, val criteria: ScreenerCriteria)

        val monitoredTargets = buildList {
            for (tab in GrowwScreenerTab.entries) {
                if (tab in deletedBuiltIns) continue
                val builtInId = ScreenerNewStockAlertTracker.builtInAlertId(tab)
                if (builtInId in alertIds) {
                    val cfg = builtInConfigs[tab]
                    add(MonitoredTarget(builtInId, cfg?.name?.trim()?.takeIf { it.isNotEmpty() } ?: tab.label, cfg?.toCriteria() ?: defaultCriteriaForTab(tab)))
                }
            }
            for (saved in savedScreeners) {
                if (!saved.isDeleted && !com.example.domain.indicator.isMasterQualityScreener(saved) && saved.id in alertIds) {
                    add(MonitoredTarget(saved.id, saved.name, saved.toCriteria()))
                }
            }
        }
        if (monitoredTargets.isEmpty()) return

        val universeStocks = com.example.data.remote.DataUsageTracker.withBackgroundAlertScope {
            marketRepository.refreshMarket(timeframe = monitoredTargets.first().criteria.timeframe, liveQuoteOnly = true)
            marketRepository.observeStocks().first()
        }
        val marketOpen = MarketHoursUtil.isIndianMarketOpen(nowMillis)
        if (!marketOpen || universeStocks.isEmpty()) return

        // Evaluate freshness independently for EVERY stock; never gate the list on `stocks.any { fresh }`.
        val freshnessBySym = com.example.data.repository.QuoteFreshnessEvaluator.evaluateBatch(
            stocks = universeStocks,
            nowMillis = nowMillis,
            marketOpen = true
        )
        val screenerEligible = universeStocks.filter {
            freshnessBySym[it.metadata.symbol.trim().uppercase(Locale.US)]?.isEligibleForScreenerAlert == true
        }
        val priceAlertEligible = universeStocks.filter {
            freshnessBySym[it.metadata.symbol.trim().uppercase(Locale.US)]?.isEligibleForPriceAlert == true
        }
        if (screenerEligible.isEmpty() && priceAlertEligible.isEmpty()) return
        BackgroundAlertMonitorStore.recordSuccessfulFetch(applicationContext, nowMillis)

        val deduped = ExchangeDeduplicator.deduplicateDomainStocks(screenerEligible)
        val dedupedPriceEligible = ExchangeDeduplicator.deduplicateDomainStocks(priceAlertEligible)
        val eligibleSymbols = LinkedHashSet<String>()
        val screenerNamesBySym = HashMap<String, MutableList<String>>()
        val historyAdditions = ArrayList<NewStockAlertNotificationItem>()
        val watchlistAdditions = ArrayList<NewDetectedStockEntry>()
        val seenBaselines = prefs.screenerAlertSeenBaselines.first().toMutableMap()
        var baselinesChanged = false

        for (target in monitoredTargets) {
            val matches = runCatching {
                ScreenerEvaluator.filterAndSort(deduped, target.criteria, alreadyDeduplicated = true)
            }.getOrElse { emptyList() }
            for (m in matches) {
                val symUpper = m.metadata.symbol.trim().uppercase(Locale.US)
                eligibleSymbols.add(symUpper)
                val list = screenerNamesBySym.getOrPut(symUpper) { ArrayList(2) }
                if (target.name !in list) list.add(target.name)
            }
            val diff = ScreenerNewStockAlertTracker.diffNewStocks(
                currentMatches = matches,
                previousBaseline = seenBaselines[target.id],
                nowMillis = nowMillis,
                criteriaHash = ScreenerNewStockAlertTracker.stableCriteriaHash(target.criteria)
            )
            seenBaselines[target.id] = diff.updatedBaseline
            baselinesChanged = true
            if (diff.newMatches.isNotEmpty()) {
                val fresh = diff.newMatches.filter {
                    BackgroundAlertMonitorStore.canFireAndMark(
                        context = applicationContext,
                        alertKey = "scr_new|${target.id}|${it.metadata.symbol.uppercase(Locale.US)}",
                        cooldownMs = ScreenerAlertNotifier.SYMBOL_SCREENER_COOLDOWN_MS,
                        oncePerIstDay = false,
                        nowMillis = nowMillis
                    )
                }
                if (fresh.isNotEmpty()) {
                    watchlistAdditions.addAll(ScreenerNewStockAlertTracker.toDetectedWatchlistEntries(target.id, target.name, fresh, nowMillis))
                    historyAdditions.addAll(ScreenerNewStockAlertTracker.toNotificationHistoryItems(target.id, target.name, fresh, nowMillis))
                    if (ScreenerAlertNotifier.hasNotificationPermission(applicationContext)) {
                        val freshnessLabels = fresh.associate { s ->
                            val symU = s.metadata.symbol.trim().uppercase(Locale.US)
                            symU to (freshnessBySym[symU]?.shortAlertLabel() ?: "UNVERIFIED")
                        }
                        ScreenerAlertNotifier.showNewStockAlerts(
                            context = applicationContext,
                            screenerId = target.id,
                            screenerName = target.name,
                            newStocks = fresh,
                            detectedAtMillis = nowMillis,
                            freshnessLabelsBySymbol = freshnessLabels
                        )
                    }
                }
            }
        }

        if (baselinesChanged) {
            seenBaselines.keys.retainAll(monitoredTargets.mapTo(HashSet()) { it.id })
            prefs.saveScreenerAlertSeenBaselines(seenBaselines)
        }

        // Strict gate: price, volume breakout, and technical alerts ONLY for verified LIVE stocks in eligibleSymbols
        if (eligibleSymbols.isNotEmpty() && dedupedPriceEligible.isNotEmpty()) {
            val gatedPriceAlerts = activePriceAlerts.filter { it.symbol.trim().uppercase(Locale.US) in eligibleSymbols }
            if (gatedPriceAlerts.isNotEmpty()) {
                val bySym = dedupedPriceEligible.filter { it.metadata.symbol.trim().uppercase(Locale.US) in eligibleSymbols }
                    .associateBy { it.metadata.symbol }
                val triggered = FinancialAnalysisCalculator.evaluateTriggeredAlerts(gatedPriceAlerts, bySym)
                    .filter { (alert, _) ->
                        BackgroundAlertMonitorStore.canFireAndMark(
                            context = applicationContext,
                            alertKey = "price_tgt|${alert.id}",
                            cooldownMs = BackgroundAlertMonitorStore.PRICE_ALERT_COOLDOWN_MS,
                            oncePerIstDay = false,
                            nowMillis = nowMillis
                        )
                    }
                if (triggered.isNotEmpty()) {
                    prefs.markAlertsTriggered(triggered, nowMillis)
                    triggered.forEach { (alert, price) ->
                        val label = freshnessBySym[alert.symbol.trim().uppercase(Locale.US)]?.shortAlertLabel()
                        PriceAlertNotifier.showAlertTriggeredNotification(applicationContext, alert, price, freshnessLabel = label)
                    }
                }
            }

            val volEvents = BackgroundAlertMonitorStore.evaluateVolumeBreakouts(applicationContext, dedupedPriceEligible, screenerNamesBySym, nowMillis)
            if (volEvents.isNotEmpty()) {
                historyAdditions.addAll(BackgroundAlertMonitorStore.volumeEventsToHistoryItems(volEvents))
                BackgroundAlertMonitorStore.dispatchVolumeBreakoutNotifications(applicationContext, volEvents)
            }

            val portfolioNormSyms = runCatching {
                prefs.portfolioHoldings.first()
                    .map { com.example.data.repository.MasterVolumeGainerHub.normalizeSymbol(it.symbol) }
                    .filter { it.isNotEmpty() }
                    .toSet()
            }.getOrDefault(emptySet())
            val techStocks = if (portfolioNormSyms.isNotEmpty()) {
                dedupedPriceEligible.filter {
                    com.example.data.repository.MasterVolumeGainerHub.normalizeSymbol(it.metadata.symbol) in portfolioNormSyms
                }
            } else {
                emptyList()
            }
            if (techStocks.isNotEmpty()) {
                val techEvents = TechnicalLevelAlertEngine.evaluateLiveCrossovers(applicationContext, techStocks, nowMillis)
                if (techEvents.isNotEmpty()) {
                    historyAdditions.addAll(TechnicalLevelAlertEngine.toHistoryItems(techEvents))
                    TechnicalLevelAlertEngine.dispatchNotifications(applicationContext, techEvents)
                }
                val pfEvents = com.example.notifications.PortfolioAlertEngine.evaluateLiveStocks(
                    context = applicationContext,
                    portfolioSymbols = portfolioNormSyms,
                    stocks = techStocks,
                    nowMillis = nowMillis
                )
                if (pfEvents.isNotEmpty()) {
                    com.example.notifications.PortfolioAlertEngine.dispatchNotifications(applicationContext, pfEvents)
                }
            }
        }

        if (watchlistAdditions.isNotEmpty()) prefs.addNewDetectedStocks(watchlistAdditions)
        if (historyAdditions.isNotEmpty()) prefs.recordNewStockAlertNotifications(historyAdditions)
    }

    private fun refreshPersistentNotification(force: Boolean = false) {
        if (!hasNotificationPermission(applicationContext)) return
        val snapshot = BackgroundAlertMonitorStore.state.value
        val title = BackgroundAlertMonitorStore.notificationTitle(snapshot)
        val subtitle = BackgroundAlertMonitorStore.notificationSubtitle(snapshot)
        val key = "${snapshot.status.name}|$title|$subtitle"
        val now = System.currentTimeMillis()
        val elapsed = now - lastNotificationUpdateMillis
        val statusChanged = !lastNotifiedKey.startsWith("${snapshot.status.name}|")
        if (!force && key == lastNotifiedKey) return
        if (!force && !statusChanged && elapsed < NOTIFICATION_MIN_UPDATE_INTERVAL_MS) return

        lastNotifiedKey = key
        lastNotificationUpdateMillis = now
        runCatching {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.notify(NOTIFICATION_ID, buildNotification(snapshot))
        }
    }

    private fun isScreenInteractive(): Boolean = runCatching {
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
        pm?.isInteractive ?: true
    }.getOrDefault(true)

    private fun isInDozeMode(): Boolean = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
            pm?.isDeviceIdleMode == true
        } else {
            false
        }
    }.getOrDefault(false)

    private fun isPowerSaveOrLowBattery(): Boolean = runCatching {
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
        if (pm?.isPowerSaveMode == true) return@runCatching true
        val batteryIntent = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        if (level >= 0 && scale > 0) {
            val pct = (level * 100) / scale
            pct < 15 && !charging
        } else {
            false
        }
    }.getOrDefault(false)

    private fun isNetworkConnected(): Boolean = runCatching {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return@runCatching true
        val network = cm.activeNetwork ?: return@runCatching false
        val caps = cm.getNetworkCapabilities(network) ?: return@runCatching false
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }.getOrDefault(true)

    private fun pushWidgetIfChanged(
        holdings: List<com.example.domain.model.PortfolioHolding>,
        stocks: List<IntradayStock>,
        nowMillis: Long,
        force: Boolean
    ) {
        if (!PortfolioHoldingsWidgetProvider.hasPinnedWidgets(applicationContext)) return
        val snapshot = PortfolioWidgetDataStore.buildSnapshotFromLiveQuotes(
            holdings = holdings,
            stocks = stocks,
            nowMillis = nowMillis
        )
        val priceSig = buildString(snapshot.holdings.size * 18) {
            for (h in snapshot.holdings) {
                append(h.symbol).append(':').append(Math.round(h.ltp * 100.0)).append(':').append(Math.round(h.dayChangePct * 100.0)).append(';')
            }
        }
        val lastPush = lastWidgetPushMillis.get()
        val elapsed = nowMillis - lastPush
        if (!force && lastPush > 0L) {
            if (priceSig == lastWidgetPriceSignature && elapsed < WIDGET_UNCHANGED_SKIP_MS) return
            if (elapsed < WIDGET_PUSH_MIN_INTERVAL_MS) return
        }
        lastWidgetPushMillis.set(nowMillis)
        lastWidgetPriceSignature = priceSig
        PortfolioWidgetDataStore.saveSnapshot(applicationContext, snapshot)
        PortfolioHoldingsWidgetProvider.updateAllWidgets(applicationContext)
    }

    private fun buildNotification(snapshot: AlertMonitorSnapshot): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPendingIntent = PendingIntent.getActivity(
            this,
            NOTIFICATION_ID,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val pauseIntent = Intent(this, LiveMarketForegroundService::class.java).apply {
            action = ACTION_PAUSE
        }
        val pausePendingIntent = PendingIntent.getService(
            this,
            NOTIFICATION_ID + 1,
            pauseIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(BackgroundAlertMonitorStore.notificationTitle(snapshot))
            .setContentText(BackgroundAlertMonitorStore.notificationSubtitle(snapshot))
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setContentIntent(contentPendingIntent)
            .addAction(0, "Pause", pausePendingIntent)
            .build()
    }

    companion object {
        private const val TAG = "LiveMarketFGS"
        const val CHANNEL_ID = "grow_live_market_sync_silent"
        const val NOTIFICATION_ID = 4109
        const val ACTION_START = "com.example.service.ACTION_START_LIVE_MARKET_SYNC"
        const val ACTION_SYNC_NOW = "com.example.service.ACTION_SYNC_NOW"
        const val ACTION_STOP = "com.example.service.ACTION_STOP_LIVE_MARKET_SYNC"
        const val ACTION_PAUSE = "com.example.service.ACTION_PAUSE_LIVE_MARKET_SYNC"
        private const val NOTIFICATION_MIN_UPDATE_INTERVAL_MS = 60_000L
        private const val WIDGET_PUSH_MIN_INTERVAL_MS = 10_000L
        private const val WIDGET_UNCHANGED_SKIP_MS = 45_000L

        private val isRunningFlag = AtomicBoolean(false)

        fun isRunning(): Boolean = isRunningFlag.get()

        fun hasNotificationPermission(context: Context): Boolean {
            val appContext = context.applicationContext
            if (!NotificationManagerCompat.from(appContext).areNotificationsEnabled()) {
                return false
            }
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ContextCompat.checkSelfPermission(
                    appContext,
                    Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED
            } else {
                true
            }
        }

        fun ensureChannel(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            val nm = context.applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                ?: return
            if (nm.getNotificationChannel(CHANNEL_ID) != null) return
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Background Alert Monitoring",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Silent ongoing status for alert-enabled screener monitoring during IST market hours (09:00–15:30 IST). Never flashes Glyph or plays sound."
                setSound(null, null)
                enableVibration(false)
                enableLights(false)
                setShowBadge(false)
            }
            nm.createNotificationChannel(channel)
        }
    }
}

/**
 * Android 13+/14+/15+ safe controller for [LiveMarketForegroundService].
 * Auto-starts whenever ≥1 Stock Screener has Alert mode ON during IST market hours
 * (unless the user explicitly paused monitoring).
 */
object LiveMarketServiceController {
    private const val TAG = "LiveMarketServiceCtrl"

    fun syncServiceState(
        context: Context,
        fromBackgroundReceiver: Boolean = false,
        hasArmedScreenersOverride: Boolean? = null
    ) {
        val appContext = context.applicationContext
        BackgroundAlertMonitorStore.hydrateIfNeeded(appContext)
        BackgroundAlertMonitorStore.refreshBatteryOptimizationState(appContext)

        val hub = GrowApplication.from(appContext)?.marketDataHub
        val armedCount = when {
            hasArmedScreenersOverride == true -> maxOf(1, hub?.getArmedScreenerCount() ?: 1)
            hasArmedScreenersOverride == false -> 0
            else -> hub?.getArmedScreenerCount() ?: 0
        }

        val prefs = GrowApplication.from(appContext)?.prefsRepository
            ?: UserPreferencesRepository(appContext)
        val userPaused = BackgroundAlertMonitorStore.isUserPaused(appContext)
        val legacyOptIn = prefs.getCachedLiveBackgroundSyncEnabledSync()

        // If user explicitly paused monitoring, stay stopped cleanly.
        if (userPaused) {
            BackgroundAlertMonitorStore.updateState {
                it.copy(
                    status = AlertMonitorStatus.PAUSED_BY_USER,
                    isPausedByUser = true,
                    isServiceRunning = false,
                    armedScreenerCount = armedCount,
                    limitationReason = "Paused by you. Resume anytime during market hours."
                )
            }
            if (LiveMarketForegroundService.isRunning()) stop(appContext)
            return
        }

        // Auto-start gate: require at least one screener with Alert mode ON
        // (unless the caller explicitly opted into legacy continuous background sync).
        if (armedCount == 0 && !legacyOptIn) {
            BackgroundAlertMonitorStore.updateState {
                it.copy(
                    status = AlertMonitorStatus.PAUSED_NO_ALERT_SCREENERS,
                    armedScreenerCount = 0,
                    eligibleSymbolCount = 0,
                    isServiceRunning = false,
                    limitationReason = "Turn Alert mode ON for any Stock Screener to monitor its stocks."
                )
            }
            if (LiveMarketForegroundService.isRunning()) stop(appContext)
            return
        }

        if (!MarketHoursUtil.isIndianMarketOpen()) {
            BackgroundAlertMonitorStore.updateState {
                it.copy(
                    status = AlertMonitorStatus.PAUSED_MARKET_CLOSED,
                    armedScreenerCount = armedCount,
                    isServiceRunning = false,
                    limitationReason = "Market closed. Auto-resumes during NSE/BSE session (${MarketHoursUtil.evaluateMarketSession().nextOpenDescription})."
                )
            }
            if (LiveMarketForegroundService.isRunning()) stop(appContext)
            return
        }

        // Android 14+/15 forbids starting dataSync FGS from background receivers / BOOT_COMPLETED.
        if (fromBackgroundReceiver) {
            BackgroundAlertMonitorStore.updateState {
                it.copy(
                    status = AlertMonitorStatus.LIMITED_BACKGROUND_START,
                    isUsingFallbackWorker = true,
                    limitationReason = "Open Grow to resume live 10s/30s monitoring (Android background-start rule)."
                )
            }
            return
        }

        // Android 13+ notification permission check -> fall back to WorkManager cleanly.
        if (!LiveMarketForegroundService.hasNotificationPermission(appContext)) {
            BackgroundAlertMonitorStore.updateState {
                it.copy(
                    status = AlertMonitorStatus.LIMITED_PERMISSION_DENIED,
                    isUsingFallbackWorker = true,
                    isServiceRunning = false,
                    armedScreenerCount = armedCount,
                    limitationReason = "Grant notification permission for instant background alerts."
                )
            }
            if (LiveMarketForegroundService.isRunning()) stop(appContext)
            PortfolioWidgetWorkScheduler.schedulePeriodic(appContext)
            ScreenerAlertScheduler.enqueueExpeditedCheckIfMarketOpen(appContext)
            return
        }

        // Android 15+ (API 35+) 6-hour rolling timeout already reached today -> keep WorkManager fallback active.
        if (Build.VERSION.SDK_INT >= 35 && BackgroundAlertMonitorStore.hasFgsTimedOutToday(appContext)) {
            ScreenerAlertScheduler.syncSchedule(appContext, hasActiveAlerts = true)
            if (LiveMarketForegroundService.isRunning()) stop(appContext)
            return
        }

        if (LiveMarketForegroundService.isRunning()) return

        val intent = Intent(appContext, LiveMarketForegroundService::class.java).apply {
            action = LiveMarketForegroundService.ACTION_START
        }
        try {
            ContextCompat.startForegroundService(appContext, intent)
        } catch (t: Throwable) {
            Log.w(TAG, "Foreground service start deferred: ${t.message}")
            BackgroundAlertMonitorStore.updateState {
                it.copy(
                    status = AlertMonitorStatus.LIMITED_BACKGROUND_START,
                    isUsingFallbackWorker = true,
                    isServiceRunning = false,
                    limitationReason = "Android deferred live monitoring start. Using 15m battery-safe fallback until you reopen Grow."
                )
            }
            PortfolioWidgetWorkScheduler.schedulePeriodic(appContext)
            ScreenerAlertScheduler.enqueueExpeditedCheckIfMarketOpen(appContext)
        }
    }

    fun triggerImmediateSync(context: Context) {
        val appContext = context.applicationContext
        if (BackgroundAlertMonitorStore.isUserPaused(appContext) ||
            !LiveMarketForegroundService.hasNotificationPermission(appContext)
        ) {
            PortfolioWidgetWorkScheduler.enqueueImmediateRefresh(appContext, forceRefresh = true)
            return
        }
        val intent = Intent(appContext, LiveMarketForegroundService::class.java).apply {
            action = LiveMarketForegroundService.ACTION_SYNC_NOW
        }
        try {
            ContextCompat.startForegroundService(appContext, intent)
        } catch (t: Throwable) {
            Log.w(TAG, "Immediate FGS sync deferred to WorkManager: ${t.message}")
            PortfolioWidgetWorkScheduler.enqueueImmediateRefresh(appContext, forceRefresh = true)
        }
    }

    fun stop(context: Context) {
        val appContext = context.applicationContext
        runCatching {
            appContext.stopService(Intent(appContext, LiveMarketForegroundService::class.java))
        }
    }
}
