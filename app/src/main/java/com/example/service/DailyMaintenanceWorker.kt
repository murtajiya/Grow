package com.example.service

import android.content.Context
import android.util.Log
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.GrowApplication
import com.example.data.local.LocalCachePruner
import com.example.data.local.MarketDatabase
import com.example.data.local.UserPreferencesRepository
import com.example.data.repository.VolumeGainerEngine
import kotlinx.coroutines.flow.first
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Battery-friendly daily WorkManager job for non-urgent maintenance:
 * 1. Prunes Room/HTTP/JSON disk caches under the 25 MB ceiling via [LocalCachePruner].
 * 2. Refreshes missing or stale 1-year daily volume bars for Portfolio and Watchlist symbols
 *    via [VolumeGainerEngine.refreshDailyHistoryNow].
 *
 * Constrained strictly to [NetworkType.CONNECTED] and `requiresBatteryNotLow = true`.
 */
class DailyMaintenanceWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = GrowApplication.from(applicationContext)
        val database = app?.database ?: MarketDatabase.getInstance(applicationContext)
        val prefs = app?.prefsRepository ?: UserPreferencesRepository(applicationContext)

        runCatching {
            LocalCachePruner.pruneIfNeeded(applicationContext, database)
        }.onFailure { err ->
            Log.w(TAG, "Daily cache prune skipped: ${err.message}")
        }

        val trackedSymbols = LinkedHashSet<String>()
        runCatching {
            prefs.portfolioHoldings.first().forEach { h ->
                val sym = h.symbol.trim().uppercase(Locale.US)
                if (sym.isNotEmpty()) trackedSymbols.add(sym)
            }
            prefs.watchlistSymbols.first().forEach { raw ->
                val sym = raw.trim().uppercase(Locale.US)
                if (sym.isNotEmpty()) trackedSymbols.add(sym)
            }
        }

        if (trackedSymbols.isNotEmpty()) {
            runCatching {
                VolumeGainerEngine.initIfNeeded(applicationContext)
                VolumeGainerEngine.refreshDailyHistoryNow(trackedSymbols)
            }.onFailure { err ->
                Log.w(TAG, "Daily VolumeGainer 1Y refresh skipped: ${err.message}")
            }
        }

        // Daily pre-market Master Quality Screener refresh (once per trading day IST)
        runCatching {
            val savedScreeners = prefs.savedScreeners.first()
            val masterScreener = com.example.data.repository.MasterQualityRepository
                .resolveMasterScreener(savedScreeners)
            val marketRepo = app?.marketRepository
                ?: com.example.data.repository.MarketRepository.getSharedInstance(applicationContext)
            val cachedStocks = marketRepo.getFullUniverseSnapshot()
            if (cachedStocks.isNotEmpty()) {
                val masterRepo = app?.masterQualityRepository
                    ?: com.example.data.repository.MasterQualityRepository(
                        dao = database.qualityFundamentalStockDao(),
                        prefsRepository = prefs
                    )
                masterRepo.runDailyScanIfNeeded(
                    screener = masterScreener,
                    stocks = cachedStocks,
                    forceRefresh = false
                )
                com.example.data.repository.FundamentalGrowthBackfillEngine.backfillMissingGrowthCells(
                    dao = database.qualityFundamentalStockDao(),
                    liveStocks = cachedStocks,
                    allowNetwork = true
                )
                com.example.data.repository.Return3YBackfillEngine.backfillMissingReturn3Y(
                    dao = database.qualityFundamentalStockDao(),
                    snapshotDao = database.stockSnapshotDao(),
                    offlineCacheDao = database.offlineCacheDao(),
                    liveStocks = cachedStocks,
                    allowNetwork = true,
                    onPersistedSnapshotPerf3Y = { sym, perf3Y ->
                        marketRepo.updateCachedPerf3y(sym, perf3Y)
                    }
                )
            }
        }.onFailure { err ->
            Log.w(TAG, "Daily Master Quality scan skipped: ${err.message}")
        }

        return Result.success()
    }

    companion object {
        private const val TAG = "DailyMaintenanceWorker"
    }
}

object DailyMaintenanceScheduler {
    private const val DAILY_WORK_NAME = "grow_daily_maintenance_worker"

    fun scheduleDaily(context: Context) {
        runCatching {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .setRequiresBatteryNotLow(true)
                .build()
            val request = PeriodicWorkRequestBuilder<DailyMaintenanceWorker>(
                repeatInterval = 24L,
                repeatIntervalTimeUnit = TimeUnit.HOURS
            )
                .setConstraints(constraints)
                .build()
            WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
                DAILY_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }.onFailure { err ->
            Log.w("DailyMaintenanceSched", "Failed to schedule daily maintenance: ${err.message}")
        }
    }
}
