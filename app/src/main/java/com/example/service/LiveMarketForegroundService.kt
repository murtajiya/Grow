package com.example.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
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

/**
 * Lightweight Android ForegroundService (`foregroundServiceType="dataSync"`) that runs exclusively
 * during active IST market hours (09:00–15:30 IST, Mon–Fri) with a silent, low-priority persistent
 * notification ("Live Market Sync Active").
 *
 * Every 12 seconds on Dispatchers.IO it:
 * 1. Polls live NSE/BSE quotes for Portfolio holdings, Watchlist symbols, and armed Screeners
 *    using the singleton [MarketRepository] (shared OkHttpClient with `.use {}` response closing).
 * 2. Persists updated prices locally into Room and [PortfolioWidgetDataStore].
 * 3. Immediately pushes updated 4-column rows to the Homescreen Widget via [PortfolioHoldingsWidgetProvider].
 * 4. Evaluates armed Screeners & Price Alerts and dispatches sound/push alerts for new matches.
 * 5. Automatically stops itself after market close (15:30 IST) or on holidays/weekends to save battery.
 */
class LiveMarketForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var pollingJob: Job? = null
    private val oneShotRequested = AtomicBoolean(false)
    @Volatile
    private var lastUniverseScanMillis: Long = 0L
    @Volatile
    private var lastNotifiedSubtitle: String = ""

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

        // Android 14+ mandates calling startForeground immediately in onStartCommand with explicit type.
        startForegroundSafely(buildNotification(subtitle = "Polling live NSE/BSE prices"))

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
        } catch (t: Throwable) {
            Log.w(TAG, "Unable to enter foreground state: ${t.message}")
            stopSelf()
        }
    }

    private fun stopServiceCleanly() {
        isRunningFlag.set(false)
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
                    val now = System.currentTimeMillis()
                    val marketOpen = MarketHoursUtil.isIndianMarketOpen(now)
                    val consumeOneShot = oneShotRequested.getAndSet(false)

                    if (!marketOpen && !consumeOneShot) {
                        // Market closed after 15:30 IST — push one final snapshot & stop to save battery
                        runCatching {
                            executeSyncCycle(
                                nowMillis = now,
                                evaluateAlerts = false,
                                isOneShot = false
                            )
                        }
                        stopServiceCleanly()
                        break
                    }

                    runCatching {
                        executeSyncCycle(
                            nowMillis = now,
                            evaluateAlerts = marketOpen,
                            isOneShot = consumeOneShot
                        )
                    }.onFailure { err ->
                        if (err is CancellationException) throw err
                        Log.w(TAG, "Live background poll cycle error: ${err.message}")
                    }

                    if (!marketOpen) {
                        stopServiceCleanly()
                        break
                    }

                    delay(POLL_INTERVAL_MS)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                Log.w(TAG, "Polling loop terminated unexpectedly: ${t.message}")
                stopServiceCleanly()
            }
        }
    }

    private suspend fun executeSyncCycle(
        nowMillis: Long,
        evaluateAlerts: Boolean,
        isOneShot: Boolean = false
    ) {
        val app = GrowApplication.from(applicationContext)
        val prefs = app?.prefsRepository ?: UserPreferencesRepository(applicationContext)
        val marketRepository = app?.marketRepository ?: MarketRepository.getSharedInstance(applicationContext)

        val holdings = prefs.portfolioHoldings.first()
        val portfolioSymbols = holdings.mapTo(LinkedHashSet(holdings.size * 2)) { it.symbol.uppercase(Locale.US) }

        // Foreground de-duplication: when the app UI is active in the foreground, ScreenerViewModel
        // already polls live Fast Lane & Slow Lane quotes in-process. Avoid duplicate network traffic
        // and simply push the latest cached Portfolio snapshot to the Homescreen Widget.
        if (GrowApplication.isAppInForeground() && !isOneShot) {
            if (holdings.isNotEmpty()) {
                val cachedPortfolioQuotes = marketRepository.getCachedStocksForSymbols(portfolioSymbols)
                if (cachedPortfolioQuotes.isNotEmpty()) {
                    val snapshot = PortfolioWidgetDataStore.buildSnapshotFromLiveQuotes(
                        holdings = holdings,
                        stocks = cachedPortfolioQuotes,
                        nowMillis = nowMillis
                    )
                    PortfolioWidgetDataStore.saveSnapshot(applicationContext, snapshot)
                    PortfolioHoldingsWidgetProvider.updateAllWidgets(applicationContext)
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
                if (saved.id in alertIds) {
                    add(MonitoredTarget(saved.id, saved.name, saved.toCriteria()))
                }
            }
        }

        val watchlistUpper = watchlist.mapTo(LinkedHashSet(watchlist.size * 2)) { it.uppercase(Locale.US) }
        val priceAlertSymbols = activePriceAlerts.mapTo(LinkedHashSet(activePriceAlerts.size * 2)) { it.symbol.uppercase(Locale.US) }
        val trackedSymbols = LinkedHashSet<String>(
            portfolioSymbols.size + watchlistUpper.size + priceAlertSymbols.size + 28
        ).apply {
            addAll(portfolioSymbols)
            addAll(priceAlertSymbols)
            addAll(watchlistUpper.take(15))
            newStocksWatchlist.take(15).forEach { add(it.symbol.uppercase(Locale.US)) }
            notificationHistory.take(10).forEach { add(it.symbol.uppercase(Locale.US)) }
        }

        // 1. Poll live quotes using lightweight batched Fast Lane every 30s; run heavier full
        // screener universe sweep at most once every 60s (or on manual one-shot sync) when alerts are armed.
        var universeStocks: List<IntradayStock> = emptyList()
        val shouldRunUniverseSweep = monitoredTargets.isNotEmpty() &&
            (isOneShot || (nowMillis - lastUniverseScanMillis) >= UNIVERSE_SCAN_MIN_INTERVAL_MS)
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

        // Batched single-request Fast Lane quote refresh for portfolio + alerts + watchlists (~12 KB)
        var fastTrackedStocks: List<IntradayStock> = emptyList()
        if (trackedSymbols.isNotEmpty()) {
            runCatching {
                marketRepository.pollFastLaneQuotes(
                    visibleSymbols = trackedSymbols,
                    forceRefresh = isOneShot
                )
            }
            fastTrackedStocks = marketRepository.getCachedStocksForSymbols(trackedSymbols)
            val cachedUpper = fastTrackedStocks.mapTo(HashSet(fastTrackedStocks.size * 2)) {
                it.metadata.symbol.uppercase(Locale.US)
            }
            val missingCritical = LinkedHashSet<String>().apply {
                portfolioSymbols.filterTo(this) { it !in cachedUpper }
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

        // 2. Push updated 4-column Portfolio rows IMMEDIATELY to the Homescreen Widget
        if (holdings.isNotEmpty()) {
            val combinedPortfolioQuotes = if (fastTrackedStocks.isNotEmpty()) {
                fastTrackedStocks
            } else if (universeStocks.isNotEmpty()) {
                universeStocks
            } else {
                marketRepository.getCachedStocksForSymbols(portfolioSymbols)
            }
            if (combinedPortfolioQuotes.isNotEmpty()) {
                val snapshot = PortfolioWidgetDataStore.buildSnapshotFromLiveQuotes(
                    holdings = holdings,
                    stocks = combinedPortfolioQuotes,
                    nowMillis = nowMillis
                )
                PortfolioWidgetDataStore.saveSnapshot(applicationContext, snapshot)
                PortfolioHoldingsWidgetProvider.updateAllWidgets(applicationContext)
            }
        } else {
            PortfolioWidgetDataStore.saveSnapshot(
                applicationContext,
                PortfolioWidgetSnapshotEmpty(nowMillis)
            )
            PortfolioHoldingsWidgetProvider.updateAllWidgets(applicationContext)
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
                            allWatchlistAdditions.addAll(
                                ScreenerNewStockAlertTracker.toDetectedWatchlistEntries(
                                    screenerId = target.id,
                                    screenerName = target.name,
                                    newStocks = diff.newMatches,
                                    detectedAtMillis = nowMillis
                                )
                            )
                            allHistoryAdditions.addAll(
                                ScreenerNewStockAlertTracker.toNotificationHistoryItems(
                                    screenerId = target.id,
                                    screenerName = target.name,
                                    newStocks = diff.newMatches,
                                    detectedAtMillis = nowMillis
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
                        prefs.recordNewStockAlertNotifications(allHistoryAdditions)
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
                    )
                    if (triggered.isNotEmpty()) {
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

        // 4. Silently update the persistent notification at most once per minute to save battery
        val timeFmt = SimpleDateFormat("HH:mm", Locale.US).apply {
            timeZone = MarketHoursUtil.IST_TIME_ZONE
        }
        val subtitle = "Updated ${timeFmt.format(Date(nowMillis))} IST • ${holdings.size} holdings • ${monitoredTargets.size} alerts"
        if (subtitle != lastNotifiedSubtitle) {
            lastNotifiedSubtitle = subtitle
            runCatching {
                val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                nm?.notify(NOTIFICATION_ID, buildNotification(subtitle))
            }
        }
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
        private const val POLL_INTERVAL_MS = 30_000L
        private const val UNIVERSE_SCAN_MIN_INTERVAL_MS = 60_000L

        private val isRunningFlag = AtomicBoolean(false)

        fun isRunning(): Boolean = isRunningFlag.get()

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
                description = "Silent background sync for Portfolio, Watchlist, Screeners, and Widget during IST market hours (09:00–15:30 IST)."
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
 * Safe controller for starting/stopping [LiveMarketForegroundService] in accordance with IST market
 * hours (09:00–15:30 IST, Mon–Fri) and Android 12+/14+ background foreground-service restrictions.
 */
object LiveMarketServiceController {
    private const val TAG = "LiveMarketServiceCtrl"

    fun syncServiceState(
        context: Context,
        fromBackgroundReceiver: Boolean = false
    ) {
        val appContext = context.applicationContext
        if (!MarketHoursUtil.isIndianMarketOpen()) {
            if (LiveMarketForegroundService.isRunning()) {
                stop(appContext)
            }
            return
        }

        if (LiveMarketForegroundService.isRunning()) return

        // On Android 14+, starting a `dataSync` foreground service directly from BOOT_COMPLETED
        // is restricted by the OS. Attempt start safely and fall back to WorkManager seamlessly.
        val intent = Intent(appContext, LiveMarketForegroundService::class.java).apply {
            action = LiveMarketForegroundService.ACTION_START
        }
        try {
            ContextCompat.startForegroundService(appContext, intent)
        } catch (t: Throwable) {
            Log.w(TAG, "Foreground service start deferred (background=$fromBackgroundReceiver): ${t.message}")
            PortfolioWidgetWorkScheduler.schedulePeriodic(appContext)
            PortfolioWidgetWorkScheduler.enqueueImmediateRefresh(appContext, forceRefresh = false)
            ScreenerAlertScheduler.enqueueExpeditedCheckIfMarketOpen(appContext)
        }
    }

    fun triggerImmediateSync(context: Context) {
        val appContext = context.applicationContext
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
