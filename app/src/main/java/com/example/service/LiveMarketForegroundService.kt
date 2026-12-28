package com.example.service

import android.Manifest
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
import android.net.NetworkCapabilities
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
import com.example.notifications.NewDetectedStockEntry
import com.example.notifications.NewStockAlertNotificationItem
import com.example.notifications.PriceAlertNotifier
import com.example.notifications.ScreenerAlertNotifier
import com.example.notifications.ScreenerAlertScheduler
import com.example.notifications.ScreenerNewStockAlertTracker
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Opt-in Android ForegroundService (`foregroundServiceType="dataSync"`) controlled by the user
 * setting "Live background sync (uses more battery)" (default OFF). Runs exclusively during active
 * IST market hours (09:00–15:30 IST, Mon–Fri) with a silent, low-priority persistent notification.
 *
 * Adaptive polling cadence on Dispatchers.IO:
 * - Screen ON (normal battery): every 30 seconds.
 * - Screen OFF: every 120 seconds, polling ONLY symbols needed for active price alerts & armed
 *   screeners (universe sweep at most once every 5 minutes if screener alerts are armed).
 * - Power Save mode or battery < 15% (not charging): every 300 seconds.
 * - No active network or Device Idle (Doze): skips network cycle cleanly.
 * - Persistent notification text updates at most once every 5 minutes and only if changed.
 * - Automatically stops itself after market close (15:30 IST), on holidays/weekends, or on
 *   Android 15 `onTimeout`.
 */
class LiveMarketForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var pollingJob: Job? = null
    private val oneShotRequested = AtomicBoolean(false)
    @Volatile
    private var lastUniverseScanMillis: Long = 0L
    @Volatile
    private var lastNotifiedSubtitle: String = ""
    @Volatile
    private var lastNotificationUpdateMillis: Long = 0L
    private val lastWidgetPushMillis = AtomicLong(0L)
    @Volatile
    private var lastWidgetPriceSignature: String = ""
    private val alertCooldownMap = java.util.concurrent.ConcurrentHashMap<String, Long>()

    override fun onCreate() {
        MarketHoursUtil.ensureIstDefaultTimeZone()
        super.onCreate()
        ensureChannel(applicationContext)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action ?: ACTION_START
        ensureChannel(applicationContext)

        if (action == ACTION_STOP) {
            stopServiceCleanly()
            return START_NOT_STICKY
        }

        // Enforce strict opt-in gate: if user has NOT enabled Live background sync, stop immediately.
        val prefs = GrowApplication.from(applicationContext)?.prefsRepository
            ?: UserPreferencesRepository(applicationContext)
        if (!prefs.getCachedLiveBackgroundSyncEnabledSync()) {
            stopServiceCleanly()
            return START_NOT_STICKY
        }

        // Android 13+/14+ notification permission check: fall back gracefully to WorkManager if denied.
        if (!hasNotificationPermission(applicationContext)) {
            Log.i(TAG, "Notification permission not granted; falling back to WorkManager")
            PortfolioWidgetWorkScheduler.schedulePeriodic(applicationContext)
            ScreenerAlertScheduler.enqueueExpeditedCheckIfMarketOpen(applicationContext)
            stopServiceCleanly()
            return START_NOT_STICKY
        }

        // Android 14+ mandates calling startForeground immediately in onStartCommand with explicit type.
        val initialSubtitle = "Adaptive market sync active"
        lastNotifiedSubtitle = initialSubtitle
        lastNotificationUpdateMillis = System.currentTimeMillis()
        startForegroundSafely(buildNotification(subtitle = initialSubtitle))

        val isOneShot = action == ACTION_SYNC_NOW
        if (isOneShot) {
            oneShotRequested.set(true)
        }

        val marketOpen = MarketHoursUtil.isIndianMarketOpen()
        if (!marketOpen && !isOneShot) {
            // Outside 09:00–15:30 IST (or weekend/holiday): do not keep service alive
            stopServiceCleanly()
            return START_NOT_STICKY
        }

        ensurePollingLoopRunning()
        return if (marketOpen) START_STICKY else START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    /**
     * Android 15 (API 35+) enforces a rolling timeout on `dataSync` foreground services.
     * Handle gracefully so the OS never throws RemoteServiceException.
     */
    override fun onTimeout(startId: Int, fgsType: Int) {
        Log.i(TAG, "dataSync FGS timeout reached; stopping cleanly and handing off to WorkManager")
        PortfolioWidgetWorkScheduler.schedulePeriodic(applicationContext)
        stopServiceCleanly()
    }

    override fun onDestroy() {
        isRunningFlag.set(false)
        GrowApplication.from(applicationContext)?.marketDataHub?.setBackgroundServiceActive(false)
        pollingJob?.cancel()
        pollingJob = null
        serviceScope.cancel()
        super.onDestroy()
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
            GrowApplication.from(applicationContext)?.marketDataHub?.setBackgroundServiceActive(true)
        } catch (t: Throwable) {
            Log.w(TAG, "Unable to enter foreground state: ${t.message}")
            stopSelf()
        }
    }

    private fun stopServiceCleanly() {
        isRunningFlag.set(false)
        GrowApplication.from(applicationContext)?.marketDataHub?.setBackgroundServiceActive(false)
        pollingJob?.cancel()
        pollingJob = null
        runCatching {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        }
        stopSelf()
    }

    private fun ensurePollingLoopRunning() {
        val current = pollingJob
        if (current != null && current.isActive) return

        pollingJob = serviceScope.launch {
            try {
                while (isActive) {
                    val prefs = GrowApplication.from(applicationContext)?.prefsRepository
                        ?: UserPreferencesRepository(applicationContext)
                    if (!prefs.getCachedLiveBackgroundSyncEnabledSync()) {
                        stopServiceCleanly()
                        break
                    }

                    val now = System.currentTimeMillis()
                    val marketOpen = MarketHoursUtil.isIndianMarketOpen(now)
                    val consumeOneShot = oneShotRequested.getAndSet(false)

                    if (!marketOpen && !consumeOneShot) {
                        // Market closed after 15:30 IST — push one final snapshot & stop to save battery
                        if (isNetworkConnected() && !isInDozeMode()) {
                            runCatching {
                                executeSyncCycle(
                                    nowMillis = now,
                                    evaluateAlerts = false,
                                    isOneShot = false,
                                    screenInteractive = isScreenInteractive()
                                )
                            }
                        }
                        stopServiceCleanly()
                        break
                    }

                    val screenInteractive = isScreenInteractive()
                    val powerConstrained = isPowerSaveOrLowBattery()

                    // Skip network cycle cleanly if offline or device is in Doze idle mode
                    if (isNetworkConnected() && !isInDozeMode()) {
                        runCatching {
                            executeSyncCycle(
                                nowMillis = now,
                                evaluateAlerts = marketOpen,
                                isOneShot = consumeOneShot,
                                screenInteractive = screenInteractive
                            )
                        }.onFailure { err ->
                            if (err is CancellationException) throw err
                            Log.w(TAG, "Live background poll cycle error: ${err.message}")
                        }
                    }

                    if (!marketOpen) {
                        stopServiceCleanly()
                        break
                    }

                    val nextDelayMs = when {
                        powerConstrained -> POWER_SAVE_POLL_INTERVAL_MS
                        !screenInteractive -> SCREEN_OFF_POLL_INTERVAL_MS
                        else -> POLL_INTERVAL_MS
                    }
                    delay(nextDelayMs)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                Log.w(TAG, "Polling loop terminated unexpectedly: ${t.message}")
                stopServiceCleanly()
            }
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

    private suspend fun executeSyncCycle(
        nowMillis: Long,
        evaluateAlerts: Boolean,
        isOneShot: Boolean = false,
        screenInteractive: Boolean = true
    ) {
        val app = GrowApplication.from(applicationContext)
        val prefs = app?.prefsRepository ?: UserPreferencesRepository(applicationContext)
        val marketRepository = app?.marketRepository ?: MarketRepository.getSharedInstance(applicationContext)

        val holdings = prefs.portfolioHoldings.first()
        val portfolioSymbols = holdings.mapTo(LinkedHashSet(holdings.size * 2)) { it.symbol.uppercase(Locale.US) }

        // When MarketDataHub is running in-process (kept alive by this foreground service),
        // MarketDataHub already executes both the Fast Lane and Universe Sweep Lane plus instant
        // screener/price alert evaluation. Avoid duplicate HTTP calls and only sync Widget + silent notification.
        val hub = app?.marketDataHub
        if ((GrowApplication.isAppInForeground() || hub != null) && !isOneShot) {
            val cachedPortfolioQuotes = if (holdings.isNotEmpty()) {
                marketRepository.getCachedStocksForSymbols(portfolioSymbols)
            } else emptyList()
            if (holdings.isNotEmpty() && cachedPortfolioQuotes.isNotEmpty()) {
                pushWidgetIfChanged(
                    holdings = holdings,
                    stocks = cachedPortfolioQuotes,
                    nowMillis = nowMillis,
                    force = false
                )
            }
            if (hub != null) {
                val activeAlertIds = prefs.screenerAlertIds.first()
                val timeFmt = SimpleDateFormat("HH:mm", Locale.US).apply {
                    timeZone = MarketHoursUtil.IST_TIME_ZONE
                }
                val subtitle = "Updated ${timeFmt.format(Date(nowMillis))} IST • ${holdings.size} holdings • ${activeAlertIds.size} alerts"
                val elapsedSinceNotify = nowMillis - lastNotificationUpdateMillis
                if (subtitle != lastNotifiedSubtitle && elapsedSinceNotify >= NOTIFICATION_MIN_UPDATE_INTERVAL_MS) {
                    lastNotifiedSubtitle = subtitle
                    lastNotificationUpdateMillis = nowMillis
                    runCatching {
                        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                        nm?.notify(NOTIFICATION_ID, buildNotification(subtitle))
                    }
                }
            }
            return
        }

        val watchlist = prefs.watchlistSymbols.first()
        val newStocksWatchlist = prefs.newStocksWatchlist.first()
        val notificationHistory = prefs.newStockAlertHistory.first()
        val activePriceAlerts = prefs.priceAlerts.first().filter { it.isEnabled && !it.isTriggered }
        val alertIds = prefs.screenerAlertIds.first()
        val savedScreeners = prefs.savedScreeners.first()
        val builtInConfigs = prefs.builtInScreenerConfigs.first()
        val deletedBuiltIns = prefs.deletedBuiltInTabs.first()

        data class MonitoredTarget(
            val id: String,
            val name: String,
            val criteria: ScreenerCriteria
        )

        val monitoredTargets = buildList {
            for (tab in GrowwScreenerTab.entries) {
                if (tab in deletedBuiltIns) continue
                val builtInId = ScreenerNewStockAlertTracker.builtInAlertId(tab)
                if (builtInId in alertIds) {
                    val customConfig = builtInConfigs[tab]
                    val name = customConfig?.name?.trim()?.takeIf { it.isNotEmpty() } ?: tab.label
                    val criteria = customConfig?.toCriteria() ?: defaultCriteriaForTab(tab)
                    add(MonitoredTarget(builtInId, name, criteria))
                }
            }
            for (saved in savedScreeners) {
                if (!saved.isDeleted &&
                    !com.example.domain.indicator.isMasterQualityScreener(saved) &&
                    saved.id in alertIds
                ) {
                    add(MonitoredTarget(saved.id, saved.name, saved.toCriteria()))
                }
            }
        }

        // Data saver / background guard: no background network work when no alerts are armed
        // unless this is an explicit user one-shot sync.
        if (!isOneShot && monitoredTargets.isEmpty() && activePriceAlerts.isEmpty()) {
            return
        }

        val watchlistUpper = watchlist.mapTo(LinkedHashSet(watchlist.size * 2)) { it.uppercase(Locale.US) }
        val priceAlertSymbols = activePriceAlerts.mapTo(LinkedHashSet(activePriceAlerts.size * 2)) { it.symbol.uppercase(Locale.US) }

        // Background battery & data saving: poll ONLY symbols required for price alerts & armed screeners
        val trackedSymbols = if (!screenInteractive && !isOneShot) {
            LinkedHashSet<String>(priceAlertSymbols.size + 4).apply {
                addAll(priceAlertSymbols)
            }
        } else {
            LinkedHashSet<String>(
                portfolioSymbols.size + watchlistUpper.size + priceAlertSymbols.size + 28
            ).apply {
                addAll(portfolioSymbols)
                addAll(priceAlertSymbols)
                addAll(watchlistUpper.take(15))
                newStocksWatchlist.take(15).forEach { add(it.symbol.uppercase(Locale.US)) }
                notificationHistory.take(10).forEach { add(it.symbol.uppercase(Locale.US)) }
            }
        }

        // 1. Adaptive universe sweep when screener alerts are armed:
        //    every 60s while screen is on, or every 5 min (300s) when screen is off.
        var universeStocks: List<IntradayStock> = emptyList()
        val minUniverseIntervalMs = if (screenInteractive) {
            UNIVERSE_SCAN_MIN_INTERVAL_MS
        } else {
            SCREEN_OFF_UNIVERSE_SCAN_INTERVAL_MS
        }
        val shouldRunUniverseSweep = monitoredTargets.isNotEmpty() &&
            (isOneShot || (nowMillis - lastUniverseScanMillis) >= minUniverseIntervalMs)
        if (shouldRunUniverseSweep) {
            lastUniverseScanMillis = nowMillis
            marketRepository.refreshMarket(
                timeframe = monitoredTargets.first().criteria.timeframe,
                liveQuoteOnly = true,
                priorityQuoteOnly = false,
                prioritySymbols = trackedSymbols
            )
            universeStocks = marketRepository.observeStocks().first()
        }

        // Batched Fast Lane quote refresh routed through the single MarketDataHub pipeline
        var fastTrackedStocks: List<IntradayStock> = emptyList()
        if (trackedSymbols.isNotEmpty()) {
            val pollUpdated = runCatching {
                val hub = app?.marketDataHub
                if (hub != null) {
                    hub.pollDeduplicated(
                        symbols = trackedSymbols,
                        forceRefresh = isOneShot
                    )
                } else {
                    marketRepository.pollFastLaneQuotes(
                        visibleSymbols = trackedSymbols,
                        forceRefresh = isOneShot
                    )
                }
            }.getOrDefault(0)
            if (pollUpdated > 0) {
                app?.marketDataHub?.notifyExternalPollResult(
                    updatedCount = pollUpdated,
                    exchangeTimestampMillis = marketRepository.getLatestExchangeTimestampMillis(),
                    fetchedAtMillis = nowMillis
                )
            }
            fastTrackedStocks = marketRepository.getCachedStocksForSymbols(trackedSymbols)
            val cachedUpper = fastTrackedStocks.mapTo(HashSet(fastTrackedStocks.size * 2)) {
                it.metadata.symbol.uppercase(Locale.US)
            }
            val missingCritical = LinkedHashSet<String>().apply {
                if (screenInteractive || isOneShot) {
                    portfolioSymbols.filterTo(this) { it !in cachedUpper }
                }
                priceAlertSymbols.filterTo(this) { it !in cachedUpper }
            }
            if (missingCritical.isNotEmpty()) {
                val fetchedMissing = runCatching {
                    marketRepository.refreshSymbolsFast(
                        symbols = missingCritical,
                        forceRefresh = true
                    )
                }.getOrElse { emptyList() }
                if (fetchedMissing.isNotEmpty()) {
                    fastTrackedStocks = (fastTrackedStocks + fetchedMissing)
                        .distinctBy { it.metadata.symbol.uppercase(Locale.US) }
                }
            }
        }

        // 2. Push updated 4-column Portfolio rows to Homescreen Widget ONLY while screen is interactive (or one-shot)
        if (screenInteractive || isOneShot) {
            if (holdings.isNotEmpty()) {
                val combinedPortfolioQuotes = if (fastTrackedStocks.isNotEmpty()) {
                    fastTrackedStocks
                } else if (universeStocks.isNotEmpty()) {
                    universeStocks
                } else {
                    marketRepository.getCachedStocksForSymbols(portfolioSymbols)
                }
                if (combinedPortfolioQuotes.isNotEmpty()) {
                    pushWidgetIfChanged(
                        holdings = holdings,
                        stocks = combinedPortfolioQuotes,
                        nowMillis = nowMillis,
                        force = isOneShot
                    )
                }
            } else {
                PortfolioWidgetDataStore.saveSnapshot(
                    applicationContext,
                    PortfolioWidgetSnapshotEmpty(nowMillis)
                )
                PortfolioHoldingsWidgetProvider.updateAllWidgets(applicationContext)
            }
        }

        // 3. Evaluate armed Screeners & Price Alerts during live market hours
        if (evaluateAlerts) {
            if (monitoredTargets.isNotEmpty() && universeStocks.isNotEmpty()) {
                val hasFreshLive = universeStocks.any {
                    !it.isFromCache && (nowMillis - it.lastUpdatedMillis) < 15L * 60L * 1000L
                }
                if (hasFreshLive) {
                    val dedupedStocks = ExchangeDeduplicator.deduplicateDomainStocks(universeStocks)
                    val seenBaselines = prefs.screenerAlertSeenBaselines.first().toMutableMap()
                    var baselinesChanged = false
                    val allWatchlistAdditions = ArrayList<NewDetectedStockEntry>()
                    val allHistoryAdditions = ArrayList<NewStockAlertNotificationItem>()
                    val canNotify = ScreenerAlertNotifier.hasNotificationPermission(applicationContext)

                    for (target in monitoredTargets) {
                        val matches = runCatching {
                            ScreenerEvaluator.filterAndSort(dedupedStocks, target.criteria, alreadyDeduplicated = true)
                        }.getOrElse { emptyList() }
                        val diff = ScreenerNewStockAlertTracker.diffNewStocks(
                            currentMatches = matches,
                            previousBaseline = seenBaselines[target.id],
                            nowMillis = nowMillis,
                            criteriaHash = ScreenerNewStockAlertTracker.stableCriteriaHash(target.criteria)
                        )
                        seenBaselines[target.id] = diff.updatedBaseline
                        baselinesChanged = true

                        if (diff.newMatches.isNotEmpty()) {
                            val matchedGroupsBySym = ScreenerEvaluator.computeMatchedGroupsBySymbol(
                                stocks = diff.newMatches,
                                cfg = target.criteria.conditionConfig
                            )
                            allWatchlistAdditions.addAll(
                                ScreenerNewStockAlertTracker.toDetectedWatchlistEntries(
                                    screenerId = target.id,
                                    screenerName = target.name,
                                    newStocks = diff.newMatches,
                                    detectedAtMillis = nowMillis,
                                    matchedGroupsBySymbol = matchedGroupsBySym
                                )
                            )
                            allHistoryAdditions.addAll(
                                ScreenerNewStockAlertTracker.toNotificationHistoryItems(
                                    screenerId = target.id,
                                    screenerName = target.name,
                                    newStocks = diff.newMatches,
                                    detectedAtMillis = nowMillis,
                                    matchedGroupsBySymbol = matchedGroupsBySym
                                )
                            )
                            if (canNotify) {
                                ScreenerAlertNotifier.showNewStockAlerts(
                                    context = applicationContext,
                                    screenerId = target.id,
                                    screenerName = target.name,
                                    newStocks = diff.newMatches,
                                    detectedAtMillis = nowMillis
                                )
                            }
                        }
                    }

                    if (allWatchlistAdditions.isNotEmpty()) {
                        prefs.addNewDetectedStocks(allWatchlistAdditions)
                    }
                    if (allHistoryAdditions.isNotEmpty()) {
                        val updatedHistory = prefs.recordNewStockAlertNotifications(allHistoryAdditions)
                        val uid = com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.uid
                        val syncRepo = com.example.GrowApplication.from(applicationContext)?.cloudSyncRepository
                        if (uid != null && syncRepo != null && updatedHistory.isNotEmpty()) {
                            runCatching { syncRepo.upsertAlertHistoryEntries(uid, updatedHistory) }
                        }
                    }
                    if (baselinesChanged) {
                        val validIds = monitoredTargets.mapTo(HashSet()) { it.id }
                        seenBaselines.keys.retainAll(validIds)
                        prefs.saveScreenerAlertSeenBaselines(seenBaselines)
                    }
                }
            }

            if (activePriceAlerts.isNotEmpty()) {
                val alertStocksBySymbol = HashMap<String, IntradayStock>(priceAlertSymbols.size * 2)
                for (stock in universeStocks) {
                    if (!stock.isFromCache && stock.metadata.symbol.uppercase(Locale.US) in priceAlertSymbols) {
                        alertStocksBySymbol[stock.metadata.symbol] = stock
                    }
                }
                for (stock in fastTrackedStocks) {
                    if (!stock.isFromCache && stock.metadata.symbol.uppercase(Locale.US) in priceAlertSymbols) {
                        alertStocksBySymbol[stock.metadata.symbol] = stock
                    }
                }
                if (alertStocksBySymbol.isNotEmpty()) {
                    val triggered = FinancialAnalysisCalculator.evaluateTriggeredAlerts(
                        alerts = activePriceAlerts,
                        stocksBySymbol = alertStocksBySymbol
                    ).filter { (alert, _) ->
                        val lastSent = alertCooldownMap[alert.id] ?: 0L
                        (nowMillis - lastSent) >= ALERT_COOLDOWN_MS
                    }
                    if (triggered.isNotEmpty()) {
                        triggered.forEach { (alert, _) -> alertCooldownMap[alert.id] = nowMillis }
                        prefs.markAlertsTriggered(triggered = triggered, triggeredAtMillis = nowMillis)
                        if (PriceAlertNotifier.hasNotificationPermission(applicationContext)) {
                            triggered.forEach { (alert, livePrice) ->
                                PriceAlertNotifier.showAlertTriggeredNotification(
                                    context = applicationContext,
                                    alert = alert,
                                    livePrice = livePrice
                                )
                            }
                        }
                    }
                }
            }
        }

        // 4. Silently update persistent notification ONLY if text changed AND at most once every 5 minutes
        val timeFmt = SimpleDateFormat("HH:mm", Locale.US).apply {
            timeZone = MarketHoursUtil.IST_TIME_ZONE
        }
        val subtitle = "Updated ${timeFmt.format(Date(nowMillis))} IST • ${holdings.size} holdings • ${monitoredTargets.size} alerts"
        val elapsedSinceNotify = nowMillis - lastNotificationUpdateMillis
        if (subtitle != lastNotifiedSubtitle && elapsedSinceNotify >= NOTIFICATION_MIN_UPDATE_INTERVAL_MS) {
            lastNotifiedSubtitle = subtitle
            lastNotificationUpdateMillis = nowMillis
            runCatching {
                val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                nm?.notify(NOTIFICATION_ID, buildNotification(subtitle))
            }
        }
    }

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
                append(h.symbol)
                append(':')
                append(Math.round(h.ltp * 100.0))
                append(':')
                append(Math.round(h.dayChangePct * 100.0))
                append(';')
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

    private fun PortfolioWidgetSnapshotEmpty(nowMillis: Long) =
        com.example.widget.PortfolioWidgetSnapshot(updatedAtMillis = nowMillis)

    private fun buildNotification(subtitle: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPendingIntent = PendingIntent.getActivity(
            this,
            NOTIFICATION_ID,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Live Market Sync Active")
            .setContentText(subtitle)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setContentIntent(contentPendingIntent)
            .build()
    }

    companion object {
        private const val TAG = "LiveMarketFGS"
        const val CHANNEL_ID = "grow_live_market_sync_silent"
        const val NOTIFICATION_ID = 4109
        const val ACTION_START = "com.example.service.ACTION_START_LIVE_MARKET_SYNC"
        const val ACTION_SYNC_NOW = "com.example.service.ACTION_SYNC_NOW"
        const val ACTION_STOP = "com.example.service.ACTION_STOP_LIVE_MARKET_SYNC"
        private const val POLL_INTERVAL_MS = 300_000L // <= 1 req / 5 min when backgrounded with armed alerts
        private const val SCREEN_OFF_POLL_INTERVAL_MS = 300_000L
        private const val POWER_SAVE_POLL_INTERVAL_MS = 300_000L
        private const val UNIVERSE_SCAN_MIN_INTERVAL_MS = 300_000L
        private const val SCREEN_OFF_UNIVERSE_SCAN_INTERVAL_MS = 300_000L
        private const val NOTIFICATION_MIN_UPDATE_INTERVAL_MS = 5L * 60L * 1000L
        private const val WIDGET_PUSH_MIN_INTERVAL_MS = 20_000L
        private const val WIDGET_UNCHANGED_SKIP_MS = 60_000L
        private const val ALERT_COOLDOWN_MS = 60_000L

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
                "Live Market Sync",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Silent opt-in background sync for Portfolio, Watchlist, Screeners, and Widget during IST market hours (09:00–15:30 IST)."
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
 * Safe controller for opt-in [LiveMarketForegroundService] in accordance with user battery
 * preferences (default OFF), IST market hours (09:00–15:30 IST, Mon–Fri), and Android 14+/15
 * `dataSync` foreground-service restrictions.
 */
object LiveMarketServiceController {
    private const val TAG = "LiveMarketServiceCtrl"

    fun syncServiceState(
        context: Context,
        fromBackgroundReceiver: Boolean = false
    ) {
        val appContext = context.applicationContext
        val prefs = GrowApplication.from(appContext)?.prefsRepository
            ?: UserPreferencesRepository(appContext)

        // Strictly opt-in: default OFF. Never run FGS when user hasn't explicitly enabled it.
        if (!prefs.getCachedLiveBackgroundSyncEnabledSync()) {
            if (LiveMarketForegroundService.isRunning()) {
                stop(appContext)
            }
            return
        }

        // Android 14+/15 prohibits starting dataSync FGS from background receivers / BOOT_COMPLETED.
        if (fromBackgroundReceiver) {
            return
        }

        if (!MarketHoursUtil.isIndianMarketOpen()) {
            if (LiveMarketForegroundService.isRunning()) {
                stop(appContext)
            }
            return
        }

        // Android 13+/14+ compliance: if notifications are denied, fall back to WorkManager cleanly.
        if (!LiveMarketForegroundService.hasNotificationPermission(appContext)) {
            if (LiveMarketForegroundService.isRunning()) {
                stop(appContext)
            }
            PortfolioWidgetWorkScheduler.schedulePeriodic(appContext)
            ScreenerAlertScheduler.enqueueExpeditedCheckIfMarketOpen(appContext)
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
            PortfolioWidgetWorkScheduler.schedulePeriodic(appContext)
            ScreenerAlertScheduler.enqueueExpeditedCheckIfMarketOpen(appContext)
        }
    }

    fun triggerImmediateSync(context: Context) {
        val appContext = context.applicationContext
        val prefs = GrowApplication.from(appContext)?.prefsRepository
            ?: UserPreferencesRepository(appContext)
        if (!prefs.getCachedLiveBackgroundSyncEnabledSync() ||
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
