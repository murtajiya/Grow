package com.example.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.example.util.MarketHoursUtil
import com.example.widget.PortfolioHoldingsWidgetProvider
import com.example.widget.PortfolioWidgetWorkScheduler

/**
 * Resumes homescreen widget auto-refresh and live IST market-hours synchronization automatically
 * after device reboot (`BOOT_COMPLETED`) or app update (`MY_PACKAGE_REPLACED`).
 */
class MarketBootAndUpdateReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED &&
            action != Intent.ACTION_MY_PACKAGE_REPLACED &&
            action != ACTION_QUICKBOOT_POWERON
        ) {
            return
        }

        val appContext = context.applicationContext
        MarketHoursUtil.ensureIstDefaultTimeZone()
        Log.i(TAG, "Received $action — restoring homescreen widget & live market sync schedule")

        // Immediately re-render pinned widgets from persisted local snapshot
        PortfolioHoldingsWidgetProvider.updateAllWidgets(appContext)

        // Restore WorkManager periodic schedule and trigger an immediate refresh
        PortfolioWidgetWorkScheduler.schedulePeriodic(appContext)
        PortfolioWidgetWorkScheduler.enqueueImmediateRefresh(
            context = appContext,
            forceRefresh = MarketHoursUtil.isIndianMarketOpen()
        )

        // Start foreground live sync automatically if reboot/update happened during IST market hours
        LiveMarketServiceController.syncServiceState(
            context = appContext,
            fromBackgroundReceiver = true
        )
    }

    companion object {
        private const val TAG = "MarketBootReceiver"
        private const val ACTION_QUICKBOOT_POWERON = "android.intent.action.QUICKBOOT_POWERON"
    }
}
