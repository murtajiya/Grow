package com.example.widget

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.action.ActionParameters
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.example.MainActivity
import com.example.R
import com.example.notifications.PriceAlertNotifier
import com.example.ui.components.Formatters
import com.example.util.MarketHoursUtil
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

/**
 * Jetpack Glance Home Screen Widget displaying live portfolio total value, overall P&L
 * (₹ & %), intraday 1D %Chg, and a scrollable list of holdings synced via WorkManager
 * during active IST market hours (09:00–15:30 IST).
 */
class PortfolioGlanceWidget : GlanceAppWidget() {

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val snapshot = PortfolioWidgetDataStore.loadSnapshot(context.applicationContext)
        provideContent {
            GlanceTheme {
                PortfolioWidgetContent(
                    context = context.applicationContext,
                    snapshot = snapshot
                )
            }
        }
    }

    @Composable
    private fun PortfolioWidgetContent(
        context: Context,
        snapshot: PortfolioWidgetSnapshot
    ) {
        val hasHoldings = snapshot.holdings.isNotEmpty()
        val overallPnlInr = snapshot.totalValue - snapshot.totalInvested
        val pnlPositive = overallPnlInr >= 0.0
        val dayPositive = snapshot.dayChangePct >= 0.0

        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
        }

        val updatedTimeText = if (snapshot.updatedAtMillis > 0L) {
            val fmt = SimpleDateFormat("HH:mm", Locale.US).apply {
                timeZone = MarketHoursUtil.IST_TIME_ZONE
            }
            "${fmt.format(Date(snapshot.updatedAtMillis))} IST"
        } else {
            ""
        }

        Column(
            modifier = GlanceModifier
                .fillMaxSize()
                .background(ColorProvider(BG_DARK))
                .cornerRadius(16.dp)
                .padding(10.dp)
        ) {
            // Top bar: Title + IST timestamp + Manual Refresh button
            Row(
                modifier = GlanceModifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (hasHoldings) "Grow Portfolio (${snapshot.holdings.size})" else "Grow Portfolio",
                    style = TextStyle(
                        color = ColorProvider(TEXT_PRIMARY),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    maxLines = 1,
                    modifier = GlanceModifier
                        .defaultWeight()
                        .clickable(actionStartActivity(openAppIntent))
                )

                if (updatedTimeText.isNotEmpty()) {
                    Text(
                        text = updatedTimeText,
                        style = TextStyle(
                            color = ColorProvider(TEXT_MUTED),
                            fontSize = 10.sp
                        ),
                        maxLines = 1
                    )
                    Spacer(modifier = GlanceModifier.width(6.dp))
                }

                Box(
                    contentAlignment = Alignment.Center,
                    modifier = GlanceModifier
                        .size(28.dp)
                        .background(ColorProvider(SURFACE_ELEVATED))
                        .cornerRadius(8.dp)
                        .clickable(actionRunCallback<RefreshPortfolioGlanceAction>())
                ) {
                    Image(
                        provider = ImageProvider(R.drawable.ic_widget_refresh),
                        contentDescription = "Refresh portfolio prices",
                        modifier = GlanceModifier.size(16.dp)
                    )
                }
            }

            Spacer(modifier = GlanceModifier.height(6.dp))

            // Portfolio Summary Strip: Total Value, Overall P&L (₹ & %), Today 1D %Chg
            Row(
                modifier = GlanceModifier
                    .fillMaxWidth()
                    .background(ColorProvider(SURFACE_ELEVATED))
                    .cornerRadius(10.dp)
                    .padding(horizontal = 8.dp, vertical = 6.dp)
                    .clickable(actionStartActivity(openAppIntent)),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = GlanceModifier.defaultWeight()) {
                    Text(
                        text = "VALUE",
                        style = TextStyle(
                            color = ColorProvider(TEXT_MUTED),
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Medium
                        ),
                        maxLines = 1
                    )
                    Text(
                        text = if (hasHoldings) Formatters.formatInr(snapshot.totalValue, decimals = 0) else "—",
                        style = TextStyle(
                            color = ColorProvider(TEXT_PRIMARY),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        maxLines = 1
                    )
                }

                Column(
                    modifier = GlanceModifier.defaultWeight(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "OVERALL P&L",
                        style = TextStyle(
                            color = ColorProvider(TEXT_MUTED),
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Medium
                        ),
                        maxLines = 1
                    )
                    val pnlText = if (hasHoldings) {
                        val sign = if (pnlPositive) "+" else "-"
                        val pctSign = if (snapshot.overallPnlPct >= 0.0) "+" else ""
                        String.format(
                            Locale.US,
                            "%s₹%s (%s%.1f%%)",
                            sign,
                            Formatters.formatNumber(abs(overallPnlInr), 0),
                            pctSign,
                            snapshot.overallPnlPct
                        )
                    } else {
                        "—"
                    }
                    Text(
                        text = pnlText,
                        style = TextStyle(
                            color = ColorProvider(
                                when {
                                    !hasHoldings -> TEXT_MUTED
                                    pnlPositive -> COLOR_GAIN
                                    else -> COLOR_LOSS
                                }
                            ),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center
                        ),
                        maxLines = 1
                    )
                }

                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = "1D CHG",
                        style = TextStyle(
                            color = ColorProvider(TEXT_MUTED),
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Medium
                        ),
                        maxLines = 1
                    )
                    val dayText = if (hasHoldings) {
                        val daySign = if (dayPositive) "+" else ""
                        String.format(Locale.US, "%s%.2f%%", daySign, snapshot.dayChangePct)
                    } else {
                        "—"
                    }
                    Text(
                        text = dayText,
                        style = TextStyle(
                            color = ColorProvider(
                                when {
                                    !hasHoldings -> TEXT_MUTED
                                    dayPositive -> COLOR_GAIN
                                    else -> COLOR_LOSS
                                }
                            ),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        maxLines = 1
                    )
                }
            }

            Spacer(modifier = GlanceModifier.height(6.dp))

            if (!hasHoldings) {
                Box(
                    modifier = GlanceModifier
                        .fillMaxSize()
                        .clickable(actionStartActivity(openAppIntent)),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Add holdings in Grow Portfolio to see live prices here",
                        style = TextStyle(
                            color = ColorProvider(TEXT_MUTED),
                            fontSize = 11.sp,
                            textAlign = TextAlign.Center
                        ),
                        modifier = GlanceModifier.padding(horizontal = 8.dp)
                    )
                }
            } else {
                // Column labels: ONLY 4 columns (Symbol, 1D ₹, 1D %, Overall %)
                Row(
                    modifier = GlanceModifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "SYMBOL",
                        style = TextStyle(color = ColorProvider(TEXT_MUTED), fontSize = 9.sp, fontWeight = FontWeight.Bold),
                        modifier = GlanceModifier.defaultWeight()
                    )
                    Text(
                        text = "1D ₹",
                        style = TextStyle(color = ColorProvider(TEXT_MUTED), fontSize = 9.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.End),
                        modifier = GlanceModifier.width(62.dp)
                    )
                    Text(
                        text = "1D %",
                        style = TextStyle(color = ColorProvider(TEXT_MUTED), fontSize = 9.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.End),
                        modifier = GlanceModifier.width(52.dp)
                    )
                    Text(
                        text = "OVERALL %",
                        style = TextStyle(color = ColorProvider(TEXT_MUTED), fontSize = 9.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.End),
                        modifier = GlanceModifier.width(58.dp)
                    )
                }

                // Native Glance scrollable list of holdings
                LazyColumn(
                    modifier = GlanceModifier.fillMaxSize()
                ) {
                    items(
                        items = snapshot.holdings,
                        itemId = { it.symbol.hashCode().toLong() }
                    ) { row ->
                        HoldingGlanceRow(context = context, row = row)
                    }
                }
            }
        }
    }

    @Composable
    private fun HoldingGlanceRow(
        context: Context,
        row: PortfolioWidgetHoldingRow
    ) {
        val safeDayInr = row.dayChangeInr.takeIf { it.isFinite() } ?: 0.0
        val safeDayPct = row.dayChangePct.takeIf { it.isFinite() } ?: 0.0
        val safePnlPct = row.holdingPnlPct.takeIf { it.isFinite() } ?: 0.0
        val dayInrPos = safeDayInr >= 0.0
        val dayPctPos = safeDayPct >= 0.0
        val pnlPos = safePnlPct >= 0.0
        val rowIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(PriceAlertNotifier.EXTRA_ALERT_SYMBOL, row.symbol)
        }

        Column(modifier = GlanceModifier.fillMaxWidth()) {
            Row(
                modifier = GlanceModifier
                    .fillMaxWidth()
                    .background(ColorProvider(ROW_BG))
                    .cornerRadius(8.dp)
                    .padding(horizontal = 6.dp, vertical = 5.dp)
                    .clickable(actionStartActivity(rowIntent)),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // 1. Symbol
                Text(
                    text = row.ticker,
                    style = TextStyle(
                        color = ColorProvider(TEXT_PRIMARY),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    maxLines = 1,
                    modifier = GlanceModifier.defaultWeight()
                )
                // 2. 1D ₹ Change
                val inrSign = if (dayInrPos) "+" else "-"
                Text(
                    text = String.format(Locale.US, "%s₹%.2f", inrSign, abs(safeDayInr)),
                    style = TextStyle(
                        color = ColorProvider(if (dayInrPos) COLOR_GAIN else COLOR_LOSS),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.End
                    ),
                    maxLines = 1,
                    modifier = GlanceModifier.width(62.dp)
                )
                // 3. 1D % Change
                val daySign = if (dayPctPos) "+" else ""
                Text(
                    text = String.format(Locale.US, "%s%.2f%%", daySign, safeDayPct),
                    style = TextStyle(
                        color = ColorProvider(if (dayPctPos) COLOR_GAIN else COLOR_LOSS),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.End
                    ),
                    maxLines = 1,
                    modifier = GlanceModifier.width(52.dp)
                )
                Spacer(modifier = GlanceModifier.width(4.dp))
                // 4. Overall % Change
                val pnlSign = if (pnlPos) "+" else ""
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = GlanceModifier
                        .width(54.dp)
                        .background(ColorProvider(if (pnlPos) PILL_GAIN_BG else PILL_LOSS_BG))
                        .cornerRadius(6.dp)
                        .padding(horizontal = 3.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = String.format(Locale.US, "%s%.2f%%", pnlSign, safePnlPct),
                        style = TextStyle(
                            color = ColorProvider(if (pnlPos) COLOR_GAIN else COLOR_LOSS),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center
                        ),
                        maxLines = 1
                    )
                }
            }
            Spacer(modifier = GlanceModifier.height(4.dp))
        }
    }

    companion object {
        private val BG_DARK = Color(0xFF0E141B)
        private val SURFACE_ELEVATED = Color(0xFF18222D)
        private val ROW_BG = Color(0xFF131C26)
        private val TEXT_PRIMARY = Color(0xFFF1F5F9)
        private val TEXT_MUTED = Color(0xFF94A3B8)
        private val COLOR_GAIN = Color(0xFF26D07C)
        private val COLOR_LOSS = Color(0xFFFF5C6C)
        private val PILL_GAIN_BG = Color(0xFF143528)
        private val PILL_LOSS_BG = Color(0xFF3A1A22)
    }
}

class RefreshPortfolioGlanceAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters
    ) {
        PortfolioWidgetWorkScheduler.schedulePeriodic(context.applicationContext)
        PortfolioWidgetWorkScheduler.enqueueImmediateRefresh(
            context = context.applicationContext,
            forceRefresh = true
        )
    }
}
