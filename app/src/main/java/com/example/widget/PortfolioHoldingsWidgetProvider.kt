package com.example.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.util.Log
import android.view.View
import android.widget.RemoteViews
import com.example.GrowApplication
import com.example.MainActivity
import com.example.R
import com.example.data.local.UserPreferencesRepository
import com.example.data.repository.MarketRepository
import com.example.util.MarketHoursUtil
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

/**
 * Active-push [AppWidgetProvider] for the Grow Portfolio Homescreen Widget.
 *
 * Updates the launcher widget instantaneously via [AppWidgetManager.updateAppWidget] and
 * [AppWidgetManager.notifyAppWidgetViewDataChanged] whenever the foreground app or the
 * IST market-hours [com.example.service.LiveMarketForegroundService] fetches live prices,
 * and supports instant on-tap refresh via [ACTION_MANUAL_REFRESH] broadcast PendingIntent.
 */
class PortfolioHoldingsWidgetProvider : AppWidgetProvider() {

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        val appContext = context.applicationContext
        PortfolioWidgetWorkScheduler.schedulePeriodic(appContext)
        if (MarketHoursUtil.isIndianMarketOpen()) {
            WidgetAlarmScheduler.scheduleNextTick(appContext)
        }
        updateAllWidgets(appContext)
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        val appContext = context.applicationContext
        PortfolioWidgetWorkScheduler.cancelPeriodic(appContext)
        WidgetAlarmScheduler.cancelTicks(appContext)
    }

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        try {
            super.onUpdate(context, appWidgetManager, appWidgetIds)
            val appContext = context.applicationContext
            // Immediately render last saved Portfolio snapshot even if market is closed or offline
            pushUpdateForIds(appContext, appWidgetManager, appWidgetIds, isSyncing = false)
            PortfolioWidgetWorkScheduler.schedulePeriodic(appContext)

            val snapshot = PortfolioWidgetDataStore.loadSnapshot(appContext)
            if (snapshot.updatedAtMillis == 0L || MarketHoursUtil.isIndianMarketOpen()) {
                if (MarketHoursUtil.isIndianMarketOpen()) {
                    WidgetAlarmScheduler.scheduleNextTick(appContext)
                }
                val pendingResult = goAsync()
                widgetScope.launch {
                    try {
                        fetchAndPushLivePortfolio(appContext)
                    } catch (e: Exception) {
                        Log.w(TAG, "onUpdate async refresh failed: ${e.message}", e)
                    } finally {
                        runCatching { pendingResult.finish() }
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "onUpdate failed: ${e.message}", e)
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        try {
            super.onReceive(context, intent)
            if (intent.action == ACTION_MANUAL_REFRESH) {
                val appContext = context.applicationContext
                // Immediately show "Syncing…" visual feedback on the widget header
                updateAllWidgets(appContext, isSyncing = true)

                val pendingResult = goAsync()
                widgetScope.launch {
                    try {
                        fetchAndPushLivePortfolio(appContext)
                    } catch (e: Exception) {
                        Log.w(TAG, "onReceive manual refresh failed: ${e.message}", e)
                    } finally {
                        runCatching { pendingResult.finish() }
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "onReceive failed: ${e.message}", e)
        }
    }

    companion object {
        private const val TAG = "PortfolioWidgetProvider"
        const val ACTION_MANUAL_REFRESH = "com.example.widget.ACTION_MANUAL_REFRESH"

        private val COLOR_GAIN = Color.parseColor("#26D07C")
        private val COLOR_LOSS = Color.parseColor("#FF5C6C")
        private val COLOR_MUTED = Color.parseColor("#90A4AE")
        private val COLOR_FRESH_TIME = Color.parseColor("#E2E8F0")
        private const val WIDGET_STALE_THRESHOLD_MS = 120_000L
        private const val DIRECT_FETCH_TIMEOUT_MS = 8_000L

        private val widgetScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        fun hasPinnedWidgets(context: Context): Boolean {
            val appContext = context.applicationContext
            return runCatching {
                val appWidgetManager = AppWidgetManager.getInstance(appContext)
                val componentName = ComponentName(appContext, PortfolioHoldingsWidgetProvider::class.java)
                appWidgetManager.getAppWidgetIds(componentName).isNotEmpty()
            }.getOrDefault(false)
        }

        /**
         * Immediately pushes the latest persisted [PortfolioWidgetSnapshot] to every pinned
         * homescreen widget instance via `updateAppWidget` + `notifyAppWidgetViewDataChanged`.
         */
        fun updateAllWidgets(context: Context, isSyncing: Boolean = false) {
            val appContext = context.applicationContext
            runCatching {
                val appWidgetManager = AppWidgetManager.getInstance(appContext)
                val componentName = ComponentName(appContext, PortfolioHoldingsWidgetProvider::class.java)
                val appWidgetIds = appWidgetManager.getAppWidgetIds(componentName)
                if (appWidgetIds.isNotEmpty()) {
                    pushUpdateForIds(appContext, appWidgetManager, appWidgetIds, isSyncing = isSyncing)
                }
            }.onFailure { err ->
                Log.w(TAG, "updateAllWidgets failed: ${err.message}")
            }
        }

        private fun pushUpdateForIds(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetIds: IntArray,
            isSyncing: Boolean
        ) {
            if (appWidgetIds.isEmpty()) return
            try {
                val snapshot = PortfolioWidgetDataStore.loadSnapshot(context)
                for (appWidgetId in appWidgetIds) {
                    try {
                        val views = buildWidgetRemoteViews(context, appWidgetId, snapshot, isSyncing)
                        appWidgetManager.updateAppWidget(appWidgetId, views)
                    } catch (e: Exception) {
                        Log.e(TAG, "updateAppWidget failed for id=$appWidgetId: ${e.message}", e)
                    }
                }
                appWidgetManager.notifyAppWidgetViewDataChanged(appWidgetIds, R.id.widget_holdings_list)
            } catch (e: Exception) {
                Log.e(TAG, "pushUpdateForIds failed: ${e.message}", e)
            }
        }

        private fun buildWidgetRemoteViews(
            context: Context,
            appWidgetId: Int,
            snapshot: PortfolioWidgetSnapshot,
            isSyncing: Boolean
        ): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_portfolio_holdings)
            val hasHoldings = snapshot.holdings.isNotEmpty()
            val overallPnlInr = snapshot.totalValue - snapshot.totalInvested
            val pnlPositive = overallPnlInr >= 0.0
            val nowMillis = System.currentTimeMillis()
            val marketOpen = MarketHoursUtil.isIndianMarketOpen(nowMillis)
            val isStale = snapshot.updatedAtMillis <= 0L ||
                (nowMillis - snapshot.updatedAtMillis) > WIDGET_STALE_THRESHOLD_MS

            // Header title + IST updated time ("Updated HH:mm:ss" or "Market closed")
            views.setTextViewText(
                R.id.widget_title,
                if (hasHoldings) "Grow Portfolio (${snapshot.holdings.size})" else "Grow Portfolio"
            )
            // Tap-to-refresh spinner feedback
            views.setViewVisibility(R.id.widget_refresh_btn, if (isSyncing) View.GONE else View.VISIBLE)
            views.setViewVisibility(R.id.widget_refresh_progress, if (isSyncing) View.VISIBLE else View.GONE)

            val justSynced = !isSyncing && snapshot.updatedAtMillis > 0L && (nowMillis - snapshot.updatedAtMillis) in 0L..10_000L
            val updatedLabel = when {
                isSyncing -> "Syncing…"
                !marketOpen -> {
                    if (snapshot.updatedAtMillis > 0L) {
                        val fmt = SimpleDateFormat("HH:mm:ss", Locale.US).apply {
                            timeZone = MarketHoursUtil.IST_TIME_ZONE
                        }
                        if (justSynced) "Synced ${fmt.format(Date(snapshot.updatedAtMillis))}"
                        else "Closed ${fmt.format(Date(snapshot.updatedAtMillis))}"
                    } else {
                        "Market closed"
                    }
                }
                snapshot.updatedAtMillis > 0L -> {
                    val fmt = SimpleDateFormat("HH:mm:ss", Locale.US).apply {
                        timeZone = MarketHoursUtil.IST_TIME_ZONE
                    }
                    if (justSynced) "Synced ${fmt.format(Date(snapshot.updatedAtMillis))}"
                    else "Updated ${fmt.format(Date(snapshot.updatedAtMillis))}"
                }
                else -> ""
            }
            views.setTextViewText(R.id.widget_updated_time, updatedLabel)
            views.setTextColor(
                R.id.widget_updated_time,
                when {
                    isSyncing || justSynced -> COLOR_GAIN
                    !marketOpen || isStale -> COLOR_MUTED
                    else -> COLOR_FRESH_TIME
                }
            )

            // Summary strip: Compact Value, Today 1D ₹ (%), Overall P&L ₹ (%)
            views.setTextViewText(
                R.id.widget_total_value,
                if (hasHoldings) PortfolioWidgetDataStore.formatCompactInr(snapshot.totalValue) else "—"
            )

            val pnlText = if (hasHoldings) {
                PortfolioWidgetDataStore.formatSignedCompactInrWithPct(
                    amountInr = overallPnlInr,
                    pct = snapshot.overallPnlPct,
                    pctDecimals = 1
                )
            } else {
                "—"
            }
            views.setTextViewText(R.id.widget_overall_pnl_pct, pnlText)
            views.setTextColor(
                R.id.widget_overall_pnl_pct,
                when {
                    !hasHoldings -> COLOR_MUTED
                    pnlPositive -> COLOR_GAIN
                    else -> COLOR_LOSS
                }
            )

            val dayPnlInr = if (
                snapshot.dayChangeInr != 0.0 ||
                abs(snapshot.dayChangePct) <= 0.0001 ||
                snapshot.totalValue <= 0.0 ||
                snapshot.dayChangePct <= -99.9
            ) {
                snapshot.dayChangeInr
            } else {
                val prevTotal = snapshot.totalValue / (1.0 + snapshot.dayChangePct / 100.0)
                if (prevTotal.isFinite()) snapshot.totalValue - prevTotal else 0.0
            }
            val dayInrPositive = dayPnlInr >= 0.0
            val dayText = if (hasHoldings) {
                PortfolioWidgetDataStore.formatSignedCompactInrWithPct(
                    amountInr = dayPnlInr,
                    pct = snapshot.dayChangePct,
                    pctDecimals = 2
                )
            } else {
                "—"
            }
            views.setTextViewText(R.id.widget_day_chg_pct, dayText)
            views.setTextColor(
                R.id.widget_day_chg_pct,
                when {
                    !hasHoldings -> COLOR_MUTED
                    dayInrPositive -> COLOR_GAIN
                    else -> COLOR_LOSS
                }
            )

            // Bind RemoteViewsService adapter for scrollable 3-column holdings ListView
            val serviceIntent = Intent(context, PortfolioWidgetRemoteViewsService::class.java).apply {
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                data = Uri.parse(toUri(Intent.URI_INTENT_SCHEME))
            }
            @Suppress("DEPRECATION")
            views.setRemoteAdapter(R.id.widget_holdings_list, serviceIntent)
            views.setEmptyView(R.id.widget_holdings_list, R.id.widget_empty_view)

            // Tap header / root to open MainActivity cleanly without recreating task
            val openAppIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            val openAppPendingIntent = PendingIntent.getActivity(
                context,
                appWidgetId,
                openAppIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_title, openAppPendingIntent)
            views.setOnClickPendingIntent(R.id.widget_total_value, openAppPendingIntent)
            views.setOnClickPendingIntent(R.id.widget_empty_view, openAppPendingIntent)

            // ListView row click template (uses mutable flag on Android 12+ so fillInIntent extras pass through)
            val rowTemplateIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            val rowTemplateFlags = PendingIntent.FLAG_UPDATE_CURRENT or
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    PendingIntent.FLAG_MUTABLE
                } else {
                    0
                }
            val rowTemplatePendingIntent = PendingIntent.getActivity(
                context,
                appWidgetId + 10_000,
                rowTemplateIntent,
                rowTemplateFlags
            )
            views.setPendingIntentTemplate(R.id.widget_holdings_list, rowTemplatePendingIntent)

            // Manual Refresh broadcast PendingIntent on header refresh icon
            val refreshIntent = Intent(context, PortfolioHoldingsWidgetProvider::class.java).apply {
                action = ACTION_MANUAL_REFRESH
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
            }
            val refreshPendingIntent = PendingIntent.getBroadcast(
                context,
                appWidgetId + 20_000,
                refreshIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_refresh_btn, refreshPendingIntent)

            return views
        }

        /**
         * Fetches live portfolio quotes directly on Dispatchers.IO via the singleton
         * [MarketRepository] and immediately pushes the updated snapshot to all pinned widgets.
         */
        suspend fun fetchAndPushLivePortfolio(context: Context) {
            val appContext = context.applicationContext
            val nowMillis = System.currentTimeMillis()
            try {
                val app = GrowApplication.from(appContext)
                val prefs = app?.prefsRepository ?: UserPreferencesRepository(appContext)
                val holdings = prefs.portfolioHoldings.first()
                if (holdings.isEmpty()) {
                    PortfolioWidgetDataStore.saveSnapshot(
                        appContext,
                        PortfolioWidgetSnapshot(updatedAtMillis = nowMillis)
                    )
                    updateAllWidgets(appContext, isSyncing = false)
                    return
                }

                val symbols = holdings.mapTo(LinkedHashSet(holdings.size * 2)) {
                    it.symbol.uppercase(Locale.US)
                }
                val marketRepository = app?.marketRepository ?: MarketRepository.getSharedInstance(appContext)
                val freshStocks = withTimeoutOrNull(DIRECT_FETCH_TIMEOUT_MS) {
                    runCatching {
                        marketRepository.refreshSymbolsFast(
                            symbols = symbols,
                            forceRefresh = true
                        )
                    }.getOrElse { emptyList() }
                }.orEmpty()

                val effectiveStocks = if (freshStocks.isNotEmpty()) {
                    freshStocks
                } else {
                    marketRepository.getCachedStocksForSymbols(symbols)
                }

                val snapshot = PortfolioWidgetDataStore.buildSnapshotFromLiveQuotes(
                    holdings = holdings,
                    stocks = effectiveStocks,
                    nowMillis = System.currentTimeMillis()
                )
                PortfolioWidgetDataStore.saveSnapshot(appContext, snapshot)
                updateAllWidgets(appContext, isSyncing = false)
            } catch (t: Throwable) {
                Log.w(TAG, "Direct live widget refresh failed: ${t.message}")
                updateAllWidgets(appContext, isSyncing = false)
            }
        }
    }
}
