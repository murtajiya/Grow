package com.example.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import com.example.util.MarketHoursUtil
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Non-exported manifest receiver triggered by an inexact 60s `AlarmManager.setAndAllowWhileIdle`
 * tick while the screen is interactive and Indian market hours are active (09:00–15:30 IST).
 * Keeps pinned portfolio widgets fresh without requiring a foreground service or exact-alarm permission.
 */
class WidgetTickReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ACTION_WIDGET_TICK) return
        val appContext = context.applicationContext

        if (!PortfolioHoldingsWidgetProvider.hasPinnedWidgets(appContext)) {
            WidgetAlarmScheduler.cancelTicks(appContext)
            return
        }

        val pm = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val screenInteractive = pm?.isInteractive ?: true
        if (!screenInteractive || !MarketHoursUtil.isIndianMarketOpen()) {
            WidgetAlarmScheduler.cancelTicks(appContext)
            if (!MarketHoursUtil.isIndianMarketOpen()) {
                // Re-render header to "Market closed" with last close prices
                PortfolioHoldingsWidgetProvider.updateAllWidgets(appContext, isSyncing = false)
            }
            return
        }

        val pendingResult = goAsync()
        tickScope.launch {
            try {
                PortfolioHoldingsWidgetProvider.fetchAndPushLivePortfolio(appContext)
            } catch (t: Throwable) {
                Log.w(TAG, "Widget tick refresh error: ${t.message}")
            } finally {
                val stillInteractive = (appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager)
                    ?.isInteractive ?: false
                if (stillInteractive &&
                    MarketHoursUtil.isIndianMarketOpen() &&
                    PortfolioHoldingsWidgetProvider.hasPinnedWidgets(appContext)
                ) {
                    WidgetAlarmScheduler.scheduleNextTick(appContext)
                }
                runCatching { pendingResult.finish() }
            }
        }
    }

    companion object {
        private const val TAG = "WidgetTickReceiver"
        const val ACTION_WIDGET_TICK = "com.example.widget.ACTION_WIDGET_TICK"
        private val tickScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}

object WidgetAlarmScheduler {
    private const val TAG = "WidgetAlarmScheduler"
    private const val TICK_REQUEST_CODE = 42061
    const val WIDGET_INTERACTIVE_TICK_INTERVAL_MS = 60_000L

    fun scheduleNextTick(
        context: Context,
        delayMillis: Long = WIDGET_INTERACTIVE_TICK_INTERVAL_MS
    ) {
        val appContext = context.applicationContext
        if (!PortfolioHoldingsWidgetProvider.hasPinnedWidgets(appContext)) return
        if (!MarketHoursUtil.isIndianMarketOpen()) return
        runCatching {
            val am = appContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val pi = buildTickPendingIntent(appContext)
            val triggerAt = SystemClock.elapsedRealtime() + delayMillis.coerceAtLeast(30_000L)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME, triggerAt, pi)
            } else {
                am.set(AlarmManager.ELAPSED_REALTIME, triggerAt, pi)
            }
        }.onFailure { err ->
            Log.w(TAG, "scheduleNextTick failed: ${err.message}")
        }
    }

    fun cancelTicks(context: Context) {
        val appContext = context.applicationContext
        runCatching {
            val am = appContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            am.cancel(buildTickPendingIntent(appContext))
        }.onFailure { err ->
            Log.w(TAG, "cancelTicks failed: ${err.message}")
        }
    }

    private fun buildTickPendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, WidgetTickReceiver::class.java).apply {
            action = WidgetTickReceiver.ACTION_WIDGET_TICK
        }
        return PendingIntent.getBroadcast(
            context,
            TICK_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
