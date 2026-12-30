package com.example.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.example.notifications.ScreenerAlertScheduler
import com.example.util.MarketHoursUtil
import com.example.widget.PortfolioHoldingsWidgetProvider
import com.example.widget.PortfolioWidgetWorkScheduler

/**
 * Restores WorkManager schedules and cached widget display after device reboot (`BOOT_COMPLETED`)
 * or app update (`MY_PACKAGE_REPLACED`). Never starts a `dataSync` foreground service from boot
 * (restricted on Android 14+/15 and opt-in only).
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
        Log.i(TAG, "Received $action — restoring WorkManager schedules and cached widget state")

        // Re-render pinned widgets from persisted local snapshot
        PortfolioHoldingsWidgetProvider.updateAllWidgets(appContext)

        // Re-schedule WorkManager periodic jobs (never call startForegroundService from boot)
        PortfolioWidgetWorkScheduler.schedulePeriodic(appContext)
        if (MarketHoursUtil.isIndianMarketOpen()) {
            PortfolioWidgetWorkScheduler.enqueueImmediateRefresh(
                context = appContext,
                forceRefresh = false
            )
            ScreenerAlertScheduler.enqueueExpeditedCheckIfMarketOpen(appContext)
            com.example.notifications.BackgroundAlertMonitorStore.updateState {
                it.copy(
                    status = com.example.notifications.AlertMonitorStatus.LIMITED_BACKGROUND_START,
                    isUsingFallbackWorker = true,
                    isServiceRunning = false,
                    limitationReason = "Device restarted or app updated. Open Grow to resume live 10s/30s monitoring."
                )
            }
        }
    }

    companion object {
        private const val TAG = "MarketBootReceiver"
        private const val ACTION_QUICKBOOT_POWERON = "android.intent.action.QUICKBOOT_POWERON"
    }
}
