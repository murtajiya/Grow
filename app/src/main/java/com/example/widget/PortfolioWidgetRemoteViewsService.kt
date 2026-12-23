package com.example.widget

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import com.example.R
import com.example.notifications.PriceAlertNotifier
import kotlin.math.abs

/**
 * RemoteViewsService feeding the live 3-column scrollable holdings list on the
 * Android homescreen Portfolio Widget (`Symbol`, `1D ₹ (%)`, `Overall ₹ (%)`).
 */
class PortfolioWidgetRemoteViewsService : RemoteViewsService() {

    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory {
        return PortfolioHoldingsRemoteViewsFactory(applicationContext)
    }
}

private class PortfolioHoldingsRemoteViewsFactory(
    private val context: Context
) : RemoteViewsService.RemoteViewsFactory {

    @Volatile
    private var rows: List<PortfolioWidgetHoldingRow> = emptyList()

    override fun onCreate() {
        rows = try {
            PortfolioWidgetDataStore.loadSnapshot(context).holdings
        } catch (e: Exception) {
            emptyList()
        }
    }

    override fun onDataSetChanged() {
        rows = try {
            PortfolioWidgetDataStore.loadSnapshot(context).holdings
        } catch (e: Exception) {
            emptyList()
        }
    }

    override fun onDestroy() {
        rows = emptyList()
    }

    override fun getCount(): Int = rows.size

    override fun getViewAt(position: Int): RemoteViews {
        val fallback = RemoteViews(context.packageName, R.layout.widget_portfolio_row)
        return try {
            val row = rows.getOrNull(position) ?: return fallback
            val views = RemoteViews(context.packageName, R.layout.widget_portfolio_row)
            val safeDayInr = row.dayChangeInr.takeIf { it.isFinite() } ?: 0.0
            val safeDayPct = row.dayChangePct.takeIf { it.isFinite() } ?: 0.0
            val safePnlPct = row.holdingPnlPct.takeIf { it.isFinite() } ?: 0.0
            val safeCurrentValue = row.currentValue.takeIf { it.isFinite() } ?: 0.0
            val safePnlInr = if (
                row.holdingPnlInr != 0.0 ||
                abs(safePnlPct) <= 0.0001 ||
                safePnlPct <= -99.9 ||
                safeCurrentValue <= 0.0
            ) {
                row.holdingPnlInr.takeIf { it.isFinite() } ?: 0.0
            } else {
                val invested = safeCurrentValue / (1.0 + safePnlPct / 100.0)
                if (invested.isFinite()) safeCurrentValue - invested else 0.0
            }

            val dayPos = safeDayInr >= 0.0
            val pnlPos = safePnlInr >= 0.0

            // 1. Symbol
            views.setTextViewText(R.id.widget_row_symbol, row.ticker.ifBlank { row.symbol })

            // 2. 1D ₹ (%)
            views.setTextViewText(
                R.id.widget_row_day_inr_pct,
                PortfolioWidgetDataStore.formatSignedCompactInrWithPct(
                    amountInr = safeDayInr,
                    pct = safeDayPct,
                    pctDecimals = 2
                )
            )
            views.setTextColor(
                R.id.widget_row_day_inr_pct,
                if (dayPos) COLOR_GAIN else COLOR_LOSS
            )

            // 3. Overall ₹ (%) pill badge
            views.setTextViewText(
                R.id.widget_row_pnl_pct,
                PortfolioWidgetDataStore.formatSignedCompactInrWithPct(
                    amountInr = safePnlInr,
                    pct = safePnlPct,
                    pctDecimals = 2
                )
            )
            views.setTextColor(
                R.id.widget_row_pnl_pct,
                if (pnlPos) COLOR_GAIN else COLOR_LOSS
            )
            views.setInt(
                R.id.widget_row_pnl_pct,
                "setBackgroundResource",
                if (pnlPos) R.drawable.widget_pill_gain else R.drawable.widget_pill_loss
            )

            // Fill-in intent opens the tapped stock's detail screen directly inside MainActivity
            val fillInIntent = Intent().apply {
                putExtra(PriceAlertNotifier.EXTRA_ALERT_SYMBOL, row.symbol)
            }
            views.setOnClickFillInIntent(R.id.widget_row_root, fillInIntent)

            views
        } catch (e: Exception) {
            android.util.Log.e("PortfolioWidgetFactory", "getViewAt($position) failed: ${e.message}", e)
            fallback
        }
    }

    override fun getLoadingView(): RemoteViews? = null

    override fun getViewTypeCount(): Int = 1

    override fun getItemId(position: Int): Long {
        val row = rows.getOrNull(position) ?: return position.toLong()
        return row.symbol.hashCode().toLong()
    }

    override fun hasStableIds(): Boolean = true

    companion object {
        private val COLOR_GAIN = Color.parseColor("#26D07C")
        private val COLOR_LOSS = Color.parseColor("#FF5C6C")
    }
}
