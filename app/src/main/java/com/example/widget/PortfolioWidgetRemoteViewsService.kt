package com.example.widget

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import com.example.R
import com.example.notifications.PriceAlertNotifier
import java.util.Locale
import kotlin.math.abs

/**
 * RemoteViewsService feeding the live 4-column scrollable holdings list on the
 * Android homescreen Portfolio Widget (`Symbol`, `1D ₹ Change`, `1D % Change`, `Overall % Change`).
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
        val row = rows.getOrNull(position)
            ?: return RemoteViews(context.packageName, R.layout.widget_portfolio_row)

        val views = RemoteViews(context.packageName, R.layout.widget_portfolio_row)
        val safeDayInr = row.dayChangeInr.takeIf { it.isFinite() } ?: 0.0
        val safeDayPct = row.dayChangePct.takeIf { it.isFinite() } ?: 0.0
        val safePnlPct = row.holdingPnlPct.takeIf { it.isFinite() } ?: 0.0

        val dayInrPos = safeDayInr >= 0.0
        val dayPctPos = safeDayPct >= 0.0
        val pnlPos = safePnlPct >= 0.0

        // 1. Symbol
        views.setTextViewText(R.id.widget_row_symbol, row.ticker)

        // 2. 1D ₹ Change
        val inrSign = if (dayInrPos) "+" else "-"
        views.setTextViewText(
            R.id.widget_row_day_inr,
            String.format(Locale.US, "%s₹%.2f", inrSign, abs(safeDayInr))
        )
        views.setTextColor(
            R.id.widget_row_day_inr,
            if (dayInrPos) COLOR_GAIN else COLOR_LOSS
        )

        // 3. 1D % Change
        val daySign = if (dayPctPos) "+" else ""
        views.setTextViewText(
            R.id.widget_row_day_pct,
            String.format(Locale.US, "%s%.2f%%", daySign, safeDayPct)
        )
        views.setTextColor(
            R.id.widget_row_day_pct,
            if (dayPctPos) COLOR_GAIN else COLOR_LOSS
        )

        // 4. Overall % Change
        val pnlSign = if (pnlPos) "+" else ""
        views.setTextViewText(
            R.id.widget_row_pnl_pct,
            String.format(Locale.US, "%s%.2f%%", pnlSign, safePnlPct)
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

        return views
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
