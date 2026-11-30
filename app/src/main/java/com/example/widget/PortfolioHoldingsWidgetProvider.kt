package com.example.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.updateAll
import com.example.util.MarketHoursUtil
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * GlanceAppWidgetReceiver for the Grow Portfolio Homescreen Widget.
 * Schedules periodic WorkManager live quote syncs during active IST market hours (09:00–15:30 IST).
 */
class PortfolioHoldingsWidgetProvider : GlanceAppWidgetReceiver() {

    override val glanceAppWidget: GlanceAppWidget = PortfolioGlanceWidget()

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        PortfolioWidgetWorkScheduler.schedulePeriodic(context.applicationContext)
        PortfolioWidgetWorkScheduler.enqueueImmediateRefresh(context.applicationContext, forceRefresh = true)
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        PortfolioWidgetWorkScheduler.cancelPeriodic(context.applicationContext)
    }

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        super.onUpdate(context, appWidgetManager, appWidgetIds)
        val appContext = context.applicationContext
        PortfolioWidgetWorkScheduler.schedulePeriodic(appContext)
        val snapshot = PortfolioWidgetDataStore.loadSnapshot(appContext)
        if (snapshot.updatedAtMillis == 0L || MarketHoursUtil.isIndianMarketOpen()) {
            PortfolioWidgetWorkScheduler.enqueueImmediateRefresh(appContext, forceRefresh = false)
        }
    }

    companion object {
        private val updateScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

        fun updateAllWidgets(context: Context) {
            val appContext = context.applicationContext
            updateScope.launch {
                runCatching {
                    PortfolioGlanceWidget().updateAll(appContext)
                }
            }
        }
    }
}
