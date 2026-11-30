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
import android.widget.RemoteViews
import com.example.MainActivity
import com.example.R
import com.example.ui.components.Formatters
import com.example.util.MarketHoursUtil
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class PortfolioHoldingsWidgetProvider : AppWidgetProvider() {

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        PortfolioWidgetWorkScheduler.schedulePeriodic(context)
        PortfolioWidgetWorkScheduler.enqueueImmediateRefresh(context, forceRefresh = true)
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        PortfolioWidgetWorkScheduler.cancelPeriodic(context)
    }

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        super.onUpdate(context, appWidgetManager, appWidgetIds)
        val snapshot = PortfolioWidgetDataStore.loadSnapshot(context)
        for (widgetId in appWidgetIds) {
            renderWidget(context, appWidgetManager, widgetId, snapshot, isRefreshing = false)
        }
        PortfolioWidgetWorkScheduler.schedulePeriodic(context)
        if (snapshot.updatedAtMillis == 0L || MarketHoursUtil.isIndianMarketOpen()) {
            PortfolioWidgetWorkScheduler.enqueueImmediateRefresh(context, forceRefresh = false)
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_MANUAL_REFRESH) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(
                ComponentName(context, PortfolioHoldingsWidgetProvider::class.java)
            )
            val snapshot = PortfolioWidgetDataStore.loadSnapshot(context)
            for (id in ids) {
                renderWidget(context, manager, id, snapshot, isRefreshing = true)
            }
            PortfolioWidgetWorkScheduler.enqueueImmediateRefresh(context, forceRefresh = true)
        }
    }

    companion object {
        const val ACTION_MANUAL_REFRESH = "com.example.widget.ACTION_REFRESH_PORTFOLIO_WIDGET"

        private val COLOR_GAIN = Color.parseColor("#26D07C")
        private val COLOR_LOSS = Color.parseColor("#FF5C6C")
        private val COLOR_MUTED = Color.parseColor("#90A4AE")

        fun updateAllWidgets(context: Context) {
            runCatching {
                val appContext = context.applicationContext
                val manager = AppWidgetManager.getInstance(appContext)
                val component = ComponentName(appContext, PortfolioHoldingsWidgetProvider::class.java)
                val ids = manager.getAppWidgetIds(component)
                if (ids.isEmpty()) return
                val snapshot = PortfolioWidgetDataStore.loadSnapshot(appContext)
                for (widgetId in ids) {
                    renderWidget(appContext, manager, widgetId, snapshot, isRefreshing = false)
                }
                @Suppress("DEPRECATION")
                manager.notifyAppWidgetViewDataChanged(ids, R.id.widget_holdings_list)
            }
        }

        private fun renderWidget(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int,
            snapshot: PortfolioWidgetSnapshot,
            isRefreshing: Boolean
        ) {
            val views = RemoteViews(context.packageName, R.layout.widget_portfolio_holdings)

            val hasHoldings = snapshot.holdings.isNotEmpty()
            views.setTextViewText(
                R.id.widget_title,
                if (hasHoldings) "Grow Portfolio (${snapshot.holdings.size})" else "Grow Portfolio"
            )

            val timeLabel = when {
                isRefreshing -> "Syncing…"
                snapshot.updatedAtMillis > 0L -> {
                    val fmt = SimpleDateFormat("HH:mm", Locale.US).apply {
                        timeZone = MarketHoursUtil.IST_TIME_ZONE
                    }
                    fmt.format(Date(snapshot.updatedAtMillis))
                }
                else -> ""
            }
            views.setTextViewText(R.id.widget_updated_time, timeLabel)

            if (hasHoldings) {
                views.setTextViewText(
                    R.id.widget_total_value,
                    Formatters.formatInr(snapshot.totalValue, decimals = 0)
                )

                val pnlPos = snapshot.overallPnlPct >= 0.0
                val pnlSign = if (pnlPos) "+" else ""
                views.setTextViewText(
                    R.id.widget_overall_pnl_pct,
                    String.format(Locale.US, "%s%.2f%%", pnlSign, snapshot.overallPnlPct)
                )
                views.setTextColor(
                    R.id.widget_overall_pnl_pct,
                    if (pnlPos) COLOR_GAIN else COLOR_LOSS
                )

                val dayPos = snapshot.dayChangePct >= 0.0
                val daySign = if (dayPos) "+" else ""
                views.setTextViewText(
                    R.id.widget_day_chg_pct,
                    String.format(Locale.US, "%s%.2f%%", daySign, snapshot.dayChangePct)
                )
                views.setTextColor(
                    R.id.widget_day_chg_pct,
                    if (dayPos) COLOR_GAIN else COLOR_LOSS
                )
            } else {
                views.setTextViewText(R.id.widget_total_value, "—")
                views.setTextViewText(R.id.widget_overall_pnl_pct, "—")
                views.setTextColor(R.id.widget_overall_pnl_pct, COLOR_MUTED)
                views.setTextViewText(R.id.widget_day_chg_pct, "—")
                views.setTextColor(R.id.widget_day_chg_pct, COLOR_MUTED)
            }

            // Header tap opens main app
            val openAppIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            val openAppPi = PendingIntent.getActivity(
                context,
                appWidgetId * 10 + 1,
                openAppIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_title, openAppPi)

            // Manual refresh button triggers immediate live quote sync
            val refreshIntent = Intent(context, PortfolioHoldingsWidgetProvider::class.java).apply {
                action = ACTION_MANUAL_REFRESH
            }
            val refreshPi = PendingIntent.getBroadcast(
                context,
                appWidgetId * 10 + 2,
                refreshIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_refresh_btn, refreshPi)

            // Scrollable holdings adapter
            val serviceIntent = Intent(context, PortfolioWidgetService::class.java).apply {
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                data = Uri.parse(toUri(Intent.URI_INTENT_SCHEME))
            }
            @Suppress("DEPRECATION")
            views.setRemoteAdapter(R.id.widget_holdings_list, serviceIntent)
            views.setEmptyView(R.id.widget_holdings_list, R.id.widget_empty_view)

            // Explicit MainActivity template so tapping any stock row opens its Grow Chart directly
            val rowClickIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            val templateFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }
            val rowTemplatePi = PendingIntent.getActivity(
                context,
                appWidgetId * 10 + 3,
                rowClickIntent,
                templateFlags
            )
            views.setPendingIntentTemplate(R.id.widget_holdings_list, rowTemplatePi)

            appWidgetManager.updateAppWidget(appWidgetId, views)
        }
    }
}
