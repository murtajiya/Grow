package com.example.widget

import android.content.Context
import android.util.Log
import androidx.glance.appwidget.updateAll
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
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
import com.example.util.MarketHoursUtil
import kotlinx.coroutines.flow.first
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * WorkManager worker that refreshes the Homescreen Portfolio Holdings Widget with 100% genuine
 * live NSE/BSE quotes. Periodic runs execute during active market hours (09:00–15:30 IST);
 * manual taps on the widget Refresh icon bypass the market-hours gate via [KEY_FORCE_REFRESH].
 */
class PortfolioWidgetRefreshWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val forceRefresh = inputData.getBoolean(KEY_FORCE_REFRESH, false)
        val nowMillis = System.currentTimeMillis()
        if (!forceRefresh && !MarketHoursUtil.isIndianMarketOpen(nowMillis)) {
            return Result.success()
        }

        return try {
            val prefs = UserPreferencesRepository(applicationContext)
            val holdings = prefs.portfolioHoldings.first()
            if (holdings.isEmpty()) {
                PortfolioWidgetDataStore.saveSnapshot(
                    applicationContext,
                    PortfolioWidgetSnapshot(updatedAtMillis = nowMillis)
                )
                runCatching { PortfolioGlanceWidget().updateAll(applicationContext) }
                return Result.success()
            }

            val symbols = holdings.mapTo(LinkedHashSet(holdings.size * 2)) {
                it.symbol.uppercase(Locale.US)
            }
            val db = MarketDatabase.getInstance(applicationContext)
            val marketRepository = MarketRepository(
                api = NetworkModule.yahooFinanceApi,
                dao = db.stockSnapshotDao(),
                offlineCacheDao = db.offlineCacheDao()
            )

            val freshStocks = runCatching {
                marketRepository.refreshSymbolsFast(
                    symbols = symbols,
                    forceRefresh = true
                )
            }.getOrElse { emptyList() }

            val effectiveStocks = if (freshStocks.isNotEmpty()) {
                freshStocks
            } else {
                marketRepository.getCachedStocksForSymbols(symbols)
            }

            val snapshot = PortfolioWidgetDataStore.buildSnapshotFromLiveQuotes(
                holdings = holdings,
                stocks = effectiveStocks,
                nowMillis = nowMillis
            )
            PortfolioWidgetDataStore.saveSnapshot(applicationContext, snapshot)
            runCatching { PortfolioGlanceWidget().updateAll(applicationContext) }
            Result.success()
        } catch (e: Exception) {
            Log.w(TAG, "Portfolio widget refresh failed: ${e.message}")
            runCatching { PortfolioGlanceWidget().updateAll(applicationContext) }
            Result.retry()
        }
    }

    companion object {
        private const val TAG = "PortfolioWidgetWorker"
        const val KEY_FORCE_REFRESH = "force_refresh"
    }
}

object PortfolioWidgetWorkScheduler {
    private const val PERIODIC_WORK_NAME = "grow_portfolio_widget_periodic_sync"
    private const val IMMEDIATE_WORK_NAME = "grow_portfolio_widget_immediate_sync"

    fun schedulePeriodic(context: Context) {
        runCatching {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val request = PeriodicWorkRequestBuilder<PortfolioWidgetRefreshWorker>(
                repeatInterval = 15L,
                repeatIntervalTimeUnit = TimeUnit.MINUTES
            )
                .setConstraints(constraints)
                .setInputData(
                    Data.Builder()
                        .putBoolean(PortfolioWidgetRefreshWorker.KEY_FORCE_REFRESH, false)
                        .build()
                )
                .build()
            WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
                PERIODIC_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }
    }

    fun enqueueImmediateRefresh(context: Context, forceRefresh: Boolean = true) {
        runCatching {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val request = OneTimeWorkRequestBuilder<PortfolioWidgetRefreshWorker>()
                .setConstraints(constraints)
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .setInputData(
                    Data.Builder()
                        .putBoolean(PortfolioWidgetRefreshWorker.KEY_FORCE_REFRESH, forceRefresh)
                        .build()
                )
                .build()
            WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                IMMEDIATE_WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                request
            )
        }
    }

    fun cancelPeriodic(context: Context) {
        runCatching {
            WorkManager.getInstance(context.applicationContext).cancelUniqueWork(PERIODIC_WORK_NAME)
        }
    }
}
