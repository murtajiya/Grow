package com.example.widget

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import com.example.R
import com.example.notifications.PriceAlertNotifier
import java.util.Locale

class PortfolioWidgetService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory {
        return PortfolioWidgetRemoteViewsFactory(applicationContext)
    }
}

private class PortfolioWidgetRemoteViewsFactory(
    private val context: Context
) : RemoteViewsService.RemoteViewsFactory {

    private var rows: List<PortfolioWidgetHoldingRow> = emptyList()

    override fun onCreate() {
        rows = PortfolioWidgetDataStore.loadSnapshot(context).holdings
    }

    override fun onDataSetChanged() {
        rows = PortfolioWidgetDataStore.loadSnapshot(context).holdings
    }

    override fun onDestroy() {
        rows = emptyList()
    }

    override fun getCount(): Int = rows.size

    override fun getViewAt(position: Int): RemoteViews {
        val rv = RemoteViews(context.packageName, R.layout.widget_portfolio_row)
        val item = rows.getOrNull(position) ?: return rv

        rv.setTextViewText(R.id.widget_row_symbol, item.ticker)
        rv.setTextViewText(
            R.id.widget_row_ltp,
            if (item.ltp > 0.0) String.format(Locale.US, "₹%.2f", item.ltp) else "—"
        )

        val dayPositive = item.dayChangePct >= 0.0
        val daySign = if (dayPositive) "+" else ""
        rv.setTextViewText(
            R.id.widget_row_day_pct,
            String.format(Locale.US, "%s%.2f%%", daySign, item.dayChangePct)
        )
        rv.setTextColor(
            R.id.widget_row_day_pct,
            if (dayPositive) COLOR_GAIN else COLOR_LOSS
        )

        val pnlPositive = item.holdingPnlPct >= 0.0
        val pnlSign = if (pnlPositive) "+" else ""
        rv.setTextViewText(
            R.id.widget_row_pnl_pct,
            String.format(Locale.US, "%s%.1f%%", pnlSign, item.holdingPnlPct)
        )
        rv.setTextColor(
            R.id.widget_row_pnl_pct,
            if (pnlPositive) COLOR_GAIN else COLOR_LOSS
        )
        rv.setInt(
            R.id.widget_row_pnl_pct,
            "setBackgroundResource",
            if (pnlPositive) R.drawable.widget_pill_gain else R.drawable.widget_pill_loss
        )

        val fillInIntent = Intent().apply {
            putExtra(PriceAlertNotifier.EXTRA_ALERT_SYMBOL, item.symbol)
        }
        rv.setOnClickFillInIntent(R.id.widget_row_root, fillInIntent)
        return rv
    }

    override fun getLoadingView(): RemoteViews? = null

    override fun getViewTypeCount(): Int = 1

    override fun getItemId(position: Int): Long {
        return rows.getOrNull(position)?.symbol?.hashCode()?.toLong() ?: position.toLong()
    }

    override fun hasStableIds(): Boolean = true

    companion object {
        private val COLOR_GAIN = Color.parseColor("#26D07C")
        private val COLOR_LOSS = Color.parseColor("#FF5C6C")
    }
}
