package com.example.widget

import android.content.Context
import android.util.Log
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
import com.example.util.MarketHoursUtil
import java.util.concurrent.TimeUnit

/**
 * WorkManager worker that refreshes the Homescreen Portfolio Holdings Widget with 100% genuine
 * live NSE/BSE quotes. Skips only when outside market hours or when another path (QuoteHub,
 * WidgetTickReceiver, or manual tap) synced the widget within the last 90 seconds.
 */
class PortfolioWidgetRefreshWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val forceRefresh = inputData.getBoolean(KEY_FORCE_REFRESH, false)
        val nowMillis = System.currentTimeMillis()
        if (!forceRefresh) {
            if (!MarketHoursUtil.isIndianMarketOpen(nowMillis)) {
                PortfolioHoldingsWidgetProvider.updateAllWidgets(applicationContext, isSyncing = false)
                return Result.success()
            }
            val lastSync = PortfolioWidgetDataStore.getLastWidgetSyncMillis(applicationContext)
            if (lastSync > 0L && (nowMillis - lastSync) < FRESH_HEARTBEAT_SKIP_MS) {
                return Result.success()
            }
        }

        return try {
            PortfolioHoldingsWidgetProvider.fetchAndPushLivePortfolio(applicationContext)
            Result.success()
        } catch (e: Exception) {
            Log.w(TAG, "Portfolio widget refresh failed: ${e.message}")
            PortfolioHoldingsWidgetProvider.updateAllWidgets(applicationContext, isSyncing = false)
            Result.retry()
        }
    }

    companion object {
        private const val TAG = "PortfolioWidgetWorker"
        const val KEY_FORCE_REFRESH = "force_refresh"
        private const val FRESH_HEARTBEAT_SKIP_MS = 90_000L
    }
}

object PortfolioWidgetWorkScheduler {
    private const val PERIODIC_WORK_NAME = "grow_portfolio_widget_periodic_sync"
    private const val IMMEDIATE_WORK_NAME = "grow_portfolio_widget_immediate_sync"

    fun schedulePeriodic(context: Context) {
        runCatching {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .setRequiresBatteryNotLow(true)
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
