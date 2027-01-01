package com.example.notifications

import android.content.Context
import android.util.Log
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.data.local.MarketDatabase
import com.example.data.local.UserPreferencesRepository
import com.example.data.remote.NetworkModule
import com.example.data.repository.MarketRepository
import com.example.domain.indicator.ExchangeDeduplicator
import com.example.domain.indicator.FinancialAnalysisCalculator
import com.example.domain.indicator.ScreenerCriteria
import com.example.domain.indicator.ScreenerEvaluator
import com.example.domain.indicator.defaultCriteriaForTab
import com.example.domain.indicator.toCriteria
import com.example.domain.model.GrowwScreenerTab
import com.example.domain.model.IntradayStock
import com.example.GrowApplication
import com.example.service.LiveMarketForegroundService
import com.example.util.MarketHoursUtil
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit

/**
 * Battery-aware periodic background worker (Android WorkManager, minimum 15-minute interval)
 * that checks genuine live market data during NSE/BSE market hours (09:00–15:30 IST) and posts
 * audible phone notifications when:
 * 1) NEW stocks enter any monitored screener, or
 * 2) Custom user Buy/Sell price threshold alerts hit their target price.
 */
class ScreenerAlertWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        return try {
            val nowMillis = System.currentTimeMillis()
            // Respect market hours and avoid duplicating work already performed by the live
            // foreground app or active LiveMarketForegroundService.
            if (!MarketHoursUtil.isIndianMarketOpen(nowMillis) ||
                LiveMarketForegroundService.isRunning() ||
                GrowApplication.isAppInForeground()
            ) {
                return Result.success()
            }

            val prefs = UserPreferencesRepository(applicationContext)
            val alertIds = prefs.screenerAlertIds.first()
            val savedScreeners = prefs.savedScreeners.first()
            val builtInConfigs = prefs.builtInScreenerConfigs.first()
            val deletedBuiltIns = prefs.deletedBuiltInTabs.first()
            val activePriceAlerts = prefs.priceAlerts.first().filter { it.isEnabled && !it.isTriggered }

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

            if (monitoredTargets.isEmpty()) {
                ScreenerAlertScheduler.cancel(applicationContext)
                return Result.success()
            }

            val marketRepository = MarketRepository.getSharedInstance(applicationContext)

            // 1. Evaluate monitored screeners whose Alert mode is ON — strict single allow-list gate
            val eligibleSymbols = LinkedHashSet<String>()
            val screenerNamesBySym = HashMap<String, MutableList<String>>()
            var dedupedStocks: List<IntradayStock> = emptyList()

            val rawStocks = com.example.data.remote.DataUsageTracker.withBackgroundAlertScope {
                marketRepository.refreshMarket(
                    timeframe = monitoredTargets.first().criteria.timeframe,
                    liveQuoteOnly = true
                )
                marketRepository.observeStocks().first()
            }
            val freshnessBySym = com.example.data.repository.QuoteFreshnessEvaluator.evaluateBatch(
                stocks = rawStocks,
                nowMillis = nowMillis,
                marketOpen = true
            )
            val screenerEligible = rawStocks.filter {
                freshnessBySym[it.metadata.symbol.trim().uppercase(java.util.Locale.US)]?.isEligibleForScreenerAlert == true
            }
            val priceAlertEligible = rawStocks.filter {
                freshnessBySym[it.metadata.symbol.trim().uppercase(java.util.Locale.US)]?.isEligibleForPriceAlert == true
            }
            if (screenerEligible.isNotEmpty() || priceAlertEligible.isNotEmpty()) {
                BackgroundAlertMonitorStore.recordSuccessfulFetch(applicationContext, nowMillis)
                dedupedStocks = ExchangeDeduplicator.deduplicateDomainStocks(screenerEligible)
                val dedupedPriceEligible = ExchangeDeduplicator.deduplicateDomainStocks(priceAlertEligible)
                val seenBaselines = prefs.screenerAlertSeenBaselines.first().toMutableMap()
                var baselinesChanged = false
                val allWatchlistAdditions = ArrayList<NewDetectedStockEntry>()
                val allHistoryAdditions = ArrayList<NewStockAlertNotificationItem>()
                val canNotify = ScreenerAlertNotifier.hasNotificationPermission(applicationContext)

                for (target in monitoredTargets) {
                    val matches = runCatching {
                        ScreenerEvaluator.filterAndSort(dedupedStocks, target.criteria, alreadyDeduplicated = true)
                    }.getOrElse { emptyList() }
                    for (m in matches) {
                        val symUpper = m.metadata.symbol.trim().uppercase(java.util.Locale.US)
                        if (symUpper.isNotEmpty()) {
                            eligibleSymbols.add(symUpper)
                            val list = screenerNamesBySym.getOrPut(symUpper) { ArrayList(2) }
                            if (target.name !in list) list.add(target.name)
                        }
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
                        val freshMatches = diff.newMatches.filter { stock ->
                            BackgroundAlertMonitorStore.canFireAndMark(
                                context = applicationContext,
                                alertKey = "scr_new|${target.id}|${stock.metadata.symbol.trim().uppercase(java.util.Locale.US)}",
                                cooldownMs = ScreenerAlertNotifier.SYMBOL_SCREENER_COOLDOWN_MS,
                                oncePerIstDay = false,
                                nowMillis = nowMillis
                            )
                        }
                        if (freshMatches.isNotEmpty()) {
                            val matchedGroupsBySym = ScreenerEvaluator.computeMatchedGroupsBySymbol(
                                stocks = freshMatches,
                                cfg = target.criteria.conditionConfig
                            )
                            allWatchlistAdditions.addAll(
                                ScreenerNewStockAlertTracker.toDetectedWatchlistEntries(
                                    screenerId = target.id,
                                    screenerName = target.name,
                                    newStocks = freshMatches,
                                    detectedAtMillis = nowMillis,
                                    matchedGroupsBySymbol = matchedGroupsBySym
                                )
                            )
                            allHistoryAdditions.addAll(
                                ScreenerNewStockAlertTracker.toNotificationHistoryItems(
                                    screenerId = target.id,
                                    screenerName = target.name,
                                    newStocks = freshMatches,
                                    detectedAtMillis = nowMillis,
                                    matchedGroupsBySymbol = matchedGroupsBySym
                                )
                            )
                            if (canNotify) {
                                val freshnessLabels = freshMatches.associate { s ->
                                    val symU = s.metadata.symbol.trim().uppercase(java.util.Locale.US)
                                    symU to (freshnessBySym[symU]?.shortAlertLabel() ?: "UNVERIFIED")
                                }
                                ScreenerAlertNotifier.showNewStockAlerts(
                                    context = applicationContext,
                                    screenerId = target.id,
                                    screenerName = target.name,
                                    newStocks = freshMatches,
                                    detectedAtMillis = nowMillis,
                                    freshnessLabelsBySymbol = freshnessLabels
                                )
                            }
                        }
                    }
                }

                // 2. Price, Volume Breakout & Technical alerts ONLY for verified LIVE stocks in eligibleSymbols
                if (eligibleSymbols.isNotEmpty() && dedupedPriceEligible.isNotEmpty()) {
                    val gatedPriceAlerts = activePriceAlerts.filter {
                        it.symbol.trim().uppercase(java.util.Locale.US) in eligibleSymbols
                    }
                    if (gatedPriceAlerts.isNotEmpty()) {
                        val alertStocksBySymbol = dedupedPriceEligible
                            .filter { it.metadata.symbol.trim().uppercase(java.util.Locale.US) in eligibleSymbols }
                            .associateBy { it.metadata.symbol }
                        if (alertStocksBySymbol.isNotEmpty()) {
                            val triggered = FinancialAnalysisCalculator.evaluateTriggeredAlerts(
                                alerts = gatedPriceAlerts,
                                stocksBySymbol = alertStocksBySymbol
                            ).filter { (alert, _) ->
                                BackgroundAlertMonitorStore.canFireAndMark(
                                    context = applicationContext,
                                    alertKey = "price_tgt|${alert.id}",
                                    cooldownMs = BackgroundAlertMonitorStore.PRICE_ALERT_COOLDOWN_MS,
                                    oncePerIstDay = false,
                                    nowMillis = nowMillis
                                )
                            }
                            if (triggered.isNotEmpty()) {
                                prefs.markAlertsTriggered(triggered = triggered, triggeredAtMillis = nowMillis)
                                if (PriceAlertNotifier.hasNotificationPermission(applicationContext)) {
                                    triggered.forEach { (alert, livePrice) ->
                                        val label = freshnessBySym[alert.symbol.trim().uppercase(java.util.Locale.US)]?.shortAlertLabel()
                                        PriceAlertNotifier.showAlertTriggeredNotification(
                                            context = applicationContext,
                                            alert = alert,
                                            livePrice = livePrice,
                                            freshnessLabel = label
                                        )
                                    }
                                }
                            }
                        }
                    }

                    val volEvents = BackgroundAlertMonitorStore.evaluateVolumeBreakouts(
                        context = applicationContext,
                        stocks = dedupedPriceEligible,
                        eligibleScreenerNamesBySymbol = screenerNamesBySym,
                        nowMillis = nowMillis
                    )
                    if (volEvents.isNotEmpty()) {
                        allHistoryAdditions.addAll(BackgroundAlertMonitorStore.volumeEventsToHistoryItems(volEvents))
                        BackgroundAlertMonitorStore.dispatchVolumeBreakoutNotifications(applicationContext, volEvents)
                    }

                    val portfolioNormSyms = runCatching {
                        prefs.portfolioHoldings.first()
                            .map { com.example.data.repository.MasterVolumeGainerHub.normalizeSymbol(it.symbol) }
                            .filter { it.isNotEmpty() }
                            .toSet()
                    }.getOrDefault(emptySet())
                    val portfolioLive = if (portfolioNormSyms.isNotEmpty()) {
                        dedupedPriceEligible.filter {
                            com.example.data.repository.MasterVolumeGainerHub.normalizeSymbol(it.metadata.symbol) in portfolioNormSyms
                        }
                    } else {
                        emptyList()
                    }
                    if (portfolioLive.isNotEmpty()) {
                        val techEvents = TechnicalLevelAlertEngine.evaluateLiveCrossovers(
                            context = applicationContext,
                            monitoredStocks = portfolioLive,
                            nowMillis = nowMillis
                        )
                        if (techEvents.isNotEmpty()) {
                            allHistoryAdditions.addAll(TechnicalLevelAlertEngine.toHistoryItems(techEvents))
                            TechnicalLevelAlertEngine.dispatchNotifications(applicationContext, techEvents)
                        }
                        val pfEvents = com.example.notifications.PortfolioAlertEngine.evaluateLiveStocks(
                            context = applicationContext,
                            portfolioSymbols = portfolioNormSyms,
                            stocks = portfolioLive,
                            nowMillis = nowMillis
                        )
                        if (pfEvents.isNotEmpty()) {
                            com.example.notifications.PortfolioAlertEngine.dispatchNotifications(applicationContext, pfEvents)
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

            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            Log.w("ScreenerAlertWorker", "Background alert check failed: ${t.message}")
            Result.retry()
        }
    }
}

object ScreenerAlertScheduler {
    const val UNIQUE_WORK_NAME = "grow_screener_new_stock_alert_work"
    private const val EXPEDITED_WORK_NAME = "grow_screener_new_stock_alert_expedited"

    fun syncSchedule(
        context: Context,
        hasActiveAlerts: Boolean,
        triggerExpeditedIfMarketOpen: Boolean = false
    ) {
        runCatching {
            val workManager = WorkManager.getInstance(context.applicationContext)
            if (!hasActiveAlerts) {
                workManager.cancelUniqueWork(UNIQUE_WORK_NAME)
                workManager.cancelUniqueWork(EXPEDITED_WORK_NAME)
                return
            }
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .setRequiresBatteryNotLow(true)
                .build()
            val request = PeriodicWorkRequestBuilder<ScreenerAlertWorker>(
                repeatInterval = 15L,
                repeatIntervalTimeUnit = TimeUnit.MINUTES
            )
                .setConstraints(constraints)
                .build()
            workManager.enqueueUniquePeriodicWork(
                UNIQUE_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
            if (triggerExpeditedIfMarketOpen && MarketHoursUtil.isIndianMarketOpen()) {
                enqueueExpeditedCheckIfMarketOpen(context)
            }
        }
    }

    fun enqueueExpeditedCheckIfMarketOpen(context: Context) {
        if (!MarketHoursUtil.isIndianMarketOpen()) return
        runCatching {
            val workManager = WorkManager.getInstance(context.applicationContext)
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val expeditedRequest = OneTimeWorkRequestBuilder<ScreenerAlertWorker>()
                .setConstraints(constraints)
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .build()
            workManager.enqueueUniqueWork(
                EXPEDITED_WORK_NAME,
                ExistingWorkPolicy.KEEP,
                expeditedRequest
            )
        }
    }

    fun cancel(context: Context) {
        runCatching {
            val wm = WorkManager.getInstance(context.applicationContext)
            wm.cancelUniqueWork(UNIQUE_WORK_NAME)
            wm.cancelUniqueWork(EXPEDITED_WORK_NAME)
        }
    }
}
