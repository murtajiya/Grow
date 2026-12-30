package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.ShowChart
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.FastLocalStateStore
import com.example.domain.model.OhlcCandle
import com.example.ui.theme.LocalMarketColors
import com.example.ui.theme.TabularPriceStyle
import com.example.ui.viewmodel.PortfolioHoldingUi
import com.example.ui.viewmodel.PortfolioUiState
import com.example.util.MarketHoursUtil
import com.patrykandpatrick.vico.compose.cartesian.CartesianChartHost
import com.patrykandpatrick.vico.compose.cartesian.axis.rememberBottom
import com.patrykandpatrick.vico.compose.cartesian.axis.rememberEnd
import com.patrykandpatrick.vico.compose.cartesian.layer.rememberLine
import com.patrykandpatrick.vico.compose.cartesian.layer.rememberLineCartesianLayer
import com.patrykandpatrick.vico.compose.cartesian.rememberCartesianChart
import com.patrykandpatrick.vico.compose.cartesian.rememberVicoScrollState
import com.patrykandpatrick.vico.compose.cartesian.rememberVicoZoomState
import com.patrykandpatrick.vico.compose.common.component.rememberLineComponent
import com.patrykandpatrick.vico.compose.common.component.rememberTextComponent
import com.patrykandpatrick.vico.compose.common.fill
import com.patrykandpatrick.vico.core.cartesian.Scroll
import com.patrykandpatrick.vico.core.cartesian.Zoom
import com.patrykandpatrick.vico.core.cartesian.axis.HorizontalAxis
import com.patrykandpatrick.vico.core.cartesian.axis.VerticalAxis
import com.patrykandpatrick.vico.core.cartesian.data.CartesianChartModelProducer
import com.patrykandpatrick.vico.core.cartesian.data.CartesianLayerRangeProvider
import com.patrykandpatrick.vico.core.cartesian.data.CartesianValueFormatter
import com.patrykandpatrick.vico.core.cartesian.data.lineSeries
import com.patrykandpatrick.vico.core.cartesian.decoration.HorizontalLine
import com.patrykandpatrick.vico.core.cartesian.layer.LineCartesianLayer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max

enum class PortfolioPnlRange(val label: String, val tradingDays: Int) {
    D1("1D", 2),
    W1("1W", 6),
    M1("1M", 22),
    M3("3M", 65),
    M6("6M", 130),
    Y1("1Y", 252),
    ALL("ALL", 5000)
}

enum class PortfolioPnlDisplayMode(val label: String) {
    INR("₹"),
    PERCENT("%")
}

data class PortfolioPeriodGrowth(
    val dayPnlInr: Double = 0.0,
    val dayPnlPct: Double = 0.0,
    val hasDayData: Boolean = false,
    val weekPnlInr: Double? = null,
    val weekPnlPct: Double? = null
)

/**
 * Computes real 1D (today's change vs previous close) and 1W (7-day cumulative growth vs historical
 * daily OHLC close) P&L metrics across current portfolio holdings. Never fabricates data when
 * live quotes or historical candles are unavailable.
 */
fun computePortfolioPeriodPnlGrowth(
    holdings: List<PortfolioHoldingUi>,
    candlesBySymbol: Map<String, List<OhlcCandle>>,
    nowMillis: Long = System.currentTimeMillis()
): PortfolioPeriodGrowth {
    if (holdings.isEmpty()) return PortfolioPeriodGrowth()

    var dayDelta = 0.0
    var dayBase = 0.0
    var hasDayData = false

    val sevenDaysAgoSec = (nowMillis - 7L * 86_400_000L) / 1000L
    val threeDaysAgoSec = (nowMillis - 3L * 86_400_000L) / 1000L
    var weekCurrentSum = 0.0
    var weekBaseSum = 0.0
    var weekAnchoredCount = 0

    for (item in holdings) {
        val qty = item.holding.quantity
        if (!qty.isFinite() || qty <= 0.0) continue
        val stock = item.stock
        val livePrice = stock?.lastPrice?.takeIf { it.isFinite() && it > 0.0 }
            ?: item.holding.avgBuyPrice.takeIf { it.isFinite() && it > 0.0 }
            ?: continue

        // 1D P&L vs previous trading session close
        if (stock != null && stock.lastPrice.isFinite() && stock.lastPrice > 0.0) {
            val prevClose = stock.previousClose.takeIf { it.isFinite() && it > 0.0 }
                ?: (stock.lastPrice - stock.change).takeIf { it.isFinite() && it > 0.0 }
            if (prevClose != null) {
                dayDelta += (stock.lastPrice - prevClose) * qty
                dayBase += prevClose * qty
                hasDayData = true
            }
        }

        // 1W cumulative P&L vs daily OHLC close ~7 calendar days ago
        val symKey = item.holding.symbol.uppercase(Locale.US)
        val resolvedSymKey = stock?.metadata?.symbol?.uppercase(Locale.US)
        val candles = candlesBySymbol[symKey]
            ?: resolvedSymKey?.let { candlesBySymbol[it] }
            ?: emptyList()

        var anchorClose: Double? = null
        if (candles.isNotEmpty()) {
            var latestBeforeCutoffTs = Long.MIN_VALUE
            var latestBeforeCutoffClose: Double? = null
            var earliestValidClose: Double? = null
            var earliestValidTs = Long.MAX_VALUE
            for (c in candles) {
                if (c.timestampSec <= 0L || !c.close.isFinite() || c.close <= 0.0) continue
                if (c.timestampSec <= sevenDaysAgoSec && c.timestampSec > latestBeforeCutoffTs) {
                    latestBeforeCutoffTs = c.timestampSec
                    latestBeforeCutoffClose = c.close
                }
                if (c.timestampSec <= threeDaysAgoSec && c.timestampSec < earliestValidTs) {
                    earliestValidTs = c.timestampSec
                    earliestValidClose = c.close
                }
            }
            anchorClose = latestBeforeCutoffClose ?: earliestValidClose
        }

        weekCurrentSum += livePrice * qty
        if (anchorClose != null && anchorClose > 0.0) {
            weekBaseSum += anchorClose * qty
            weekAnchoredCount++
        } else {
            val fallbackBase = stock?.previousClose?.takeIf { it.isFinite() && it > 0.0 } ?: livePrice
            weekBaseSum += fallbackBase * qty
        }
    }

    val dayPct = if (hasDayData && dayBase > 0.0) (dayDelta / dayBase) * 100.0 else 0.0
    val hasWeekData = weekAnchoredCount > 0 && weekBaseSum > 0.0
    val weekInr = if (hasWeekData) weekCurrentSum - weekBaseSum else null
    val weekPct = if (hasWeekData && weekInr != null) (weekInr / weekBaseSum) * 100.0 else null

    return PortfolioPeriodGrowth(
        dayPnlInr = dayDelta,
        dayPnlPct = dayPct,
        hasDayData = hasDayData,
        weekPnlInr = weekInr,
        weekPnlPct = weekPct
    )
}

data class PortfolioPnlPoint(
    val dayKey: String,
    val label: String,
    val timestampSec: Long,
    val investedValue: Double,
    val marketValue: Double,
    val cumulativePnl: Double,
    val cumulativePnlPercent: Double
)

/**
 * Computes historical daily cumulative P&L for the current portfolio holdings using
 * real daily OHLC candles fetched from MarketRepository, anchored to the live
 * current portfolio valuation as the latest point.
 */
fun computePortfolioCumulativePnlSeries(
    holdings: List<PortfolioHoldingUi>,
    candlesBySymbol: Map<String, List<OhlcCandle>>,
    range: PortfolioPnlRange
): List<PortfolioPnlPoint> {
    if (holdings.isEmpty()) return emptyList()

    val indianLocale = Locale.forLanguageTag("en-IN")
    val dayKeyFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
        timeZone = MarketHoursUtil.IST_TIME_ZONE
    }
    val labelFormat = SimpleDateFormat("dd MMM", indianLocale).apply {
        timeZone = MarketHoursUtil.IST_TIME_ZONE
    }

    val holdingDailyCloses = ArrayList<Triple<PortfolioHoldingUi, Map<String, Pair<Long, Double>>, Double>>(holdings.size)
    val allDayTimestamps = HashMap<String, Long>()

    for (item in holdings) {
        val symKey = item.holding.symbol.uppercase()
        val resolvedSymKey = item.stock?.metadata?.symbol?.uppercase()
        val candles = candlesBySymbol[symKey]
            ?: resolvedSymKey?.let { candlesBySymbol[it] }
            ?: emptyList()

        val closesByDay = LinkedHashMap<String, Pair<Long, Double>>(candles.size)
        var earliestClose: Double? = null
        for (candle in candles) {
            if (candle.timestampSec <= 0L || !candle.close.isFinite() || candle.close <= 0.0) continue
            val dayKey = dayKeyFormat.format(Date(candle.timestampSec * 1000L))
            closesByDay[dayKey] = candle.timestampSec to candle.close
            if (earliestClose == null) earliestClose = candle.close
            val existingTs = allDayTimestamps[dayKey]
            if (existingTs == null || candle.timestampSec > existingTs) {
                allDayTimestamps[dayKey] = candle.timestampSec
            }
        }
        val fallbackPrice = earliestClose
            ?: item.holding.avgBuyPrice.takeIf { it > 0.0 }
            ?: item.stock?.lastPrice?.takeIf { it > 0.0 }
            ?: 0.0
        holdingDailyCloses.add(Triple(item, closesByDay, fallbackPrice))
    }

    if (allDayTimestamps.isEmpty()) return emptyList()

    val sortedDays = allDayTimestamps.keys.sorted()
    val visibleDays = if (sortedDays.size > range.tradingDays) {
        sortedDays.subList(sortedDays.size - range.tradingDays, sortedDays.size)
    } else {
        sortedDays
    }

    // Seed last-known close for each holding using the most recent candle prior to the visible window
    val firstVisibleDay = visibleDays.first()
    val runningClose = DoubleArray(holdingDailyCloses.size) { idx ->
        val (_, closesByDay, fallbackPrice) = holdingDailyCloses[idx]
        var priorClose: Double? = null
        for ((dayKey, pair) in closesByDay) {
            if (dayKey < firstVisibleDay) {
                priorClose = pair.second
            } else {
                break
            }
        }
        priorClose ?: fallbackPrice
    }

    val totalInvested = holdings.sumOf { it.investedValue }
    val points = ArrayList<PortfolioPnlPoint>(visibleDays.size + 1)

    for (dayKey in visibleDays) {
        var marketValue = 0.0
        for (idx in holdingDailyCloses.indices) {
            val (item, closesByDay, _) = holdingDailyCloses[idx]
            val dayEntry = closesByDay[dayKey]
            if (dayEntry != null) {
                runningClose[idx] = dayEntry.second
            }
            marketValue += runningClose[idx] * item.holding.quantity
        }
        val tsSec = allDayTimestamps[dayKey] ?: 0L
        val pnl = marketValue - totalInvested
        val pnlPct = if (totalInvested > 0.0) (pnl / totalInvested) * 100.0 else 0.0
        points.add(
            PortfolioPnlPoint(
                dayKey = dayKey,
                label = if (tsSec > 0L) labelFormat.format(Date(tsSec * 1000L)) else dayKey,
                timestampSec = tsSec,
                investedValue = totalInvested,
                marketValue = marketValue,
                cumulativePnl = pnl,
                cumulativePnlPercent = pnlPct
            )
        )
    }

    // Anchor latest point to live current portfolio value so chart matches Portfolio Summary Total P&L
    val nowMillis = System.currentTimeMillis()
    val todayKey = dayKeyFormat.format(Date(nowMillis))
    val liveCurrentValue = holdings.sumOf { it.currentValue }
    val livePnl = liveCurrentValue - totalInvested
    val livePnlPct = if (totalInvested > 0.0) (livePnl / totalInvested) * 100.0 else 0.0
    val livePoint = PortfolioPnlPoint(
        dayKey = todayKey,
        label = labelFormat.format(Date(nowMillis)),
        timestampSec = nowMillis / 1000L,
        investedValue = totalInvested,
        marketValue = liveCurrentValue,
        cumulativePnl = livePnl,
        cumulativePnlPercent = livePnlPct
    )

    if (points.isNotEmpty() && points.last().dayKey == todayKey) {
        points[points.lastIndex] = livePoint
    } else if (liveCurrentValue > 0.0) {
        points.add(livePoint)
    }

    return points
}

@Composable
fun PortfolioPnlGrowthChartCard(
    uiState: PortfolioUiState,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val fastStore = remember(context) { FastLocalStateStore(context.applicationContext) }
    val marketColors = LocalMarketColors.current
    var expanded by rememberSaveable { mutableStateOf(true) }
    var selectedRange by rememberSaveable {
        val saved = fastStore.getPortfolioPnlRangeName()
        val initial = saved?.let {
            runCatching { PortfolioPnlRange.valueOf(it) }.getOrNull()
        } ?: PortfolioPnlRange.M3
        mutableStateOf(initial)
    }
    var displayMode by rememberSaveable { mutableStateOf(PortfolioPnlDisplayMode.INR) }

    val series = remember(uiState.holdings, uiState.pnlHistoryCandlesBySymbol, selectedRange) {
        computePortfolioCumulativePnlSeries(
            holdings = uiState.holdings,
            candlesBySymbol = uiState.pnlHistoryCandlesBySymbol,
            range = selectedRange
        )
    }

    val latestPnl = series.lastOrNull()?.cumulativePnl ?: uiState.totalPnl
    val latestPnlPct = series.lastOrNull()?.cumulativePnlPercent ?: uiState.totalPnlPercent
    val isPositive = latestPnl >= 0.0
    val accentColor = if (isPositive) marketColors.gain else marketColors.loss
    val accentBg = if (isPositive) marketColors.gainContainer else marketColors.lossContainer

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, marketColors.cardBorder),
        modifier = modifier
            .fillMaxWidth()
            .testTag("portfolio_pnl_growth_card")
    ) {
        Column(modifier = Modifier.padding(horizontal = 9.dp, vertical = 7.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier
                        .weight(1f)
                        .clickable { expanded = !expanded }
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ShowChart,
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = "Cumulative P&L Growth",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(5.dp),
                        color = accentBg
                    ) {
                        Text(
                            text = if (displayMode == PortfolioPnlDisplayMode.INR) {
                                formatCompactSignedInr(latestPnl)
                            } else {
                                Formatters.formatSignedPercent(latestPnlPct)
                            },
                            style = TabularPriceStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                            color = accentColor,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                        )
                    }

                    // ₹ / % Mode Toggle
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                        border = BorderStroke(0.75.dp, marketColors.cardBorder)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            PortfolioPnlDisplayMode.entries.forEach { mode ->
                                val selected = displayMode == mode
                                Surface(
                                    shape = RoundedCornerShape(5.dp),
                                    color = if (selected) MaterialTheme.colorScheme.primary else androidx.compose.ui.graphics.Color.Transparent,
                                    modifier = Modifier
                                        .clickable { displayMode = mode }
                                        .testTag("pnl_mode_${mode.name.lowercase()}")
                                ) {
                                    Text(
                                        text = mode.label,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = 9.5.sp,
                                            fontWeight = FontWeight.Bold
                                        ),
                                        color = if (selected) {
                                            MaterialTheme.colorScheme.onPrimary
                                        } else {
                                            marketColors.subtleText
                                        },
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }
                    }

                    Icon(
                        imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = if (expanded) "Collapse P&L chart" else "Expand P&L chart",
                        tint = marketColors.subtleText,
                        modifier = Modifier
                            .size(18.dp)
                            .clickable { expanded = !expanded }
                    )
                }
            }

            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Spacer(modifier = Modifier.height(6.dp))

                    // Timeframe selector + date span
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier
                                .weight(1f)
                                .then(Modifier.horizontalScroll(androidx.compose.foundation.rememberScrollState()))
                        ) {
                            PortfolioPnlRange.entries.forEach { range ->
                                val isSelected = range == selectedRange
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = if (isSelected) {
                                        accentColor.copy(alpha = 0.16f)
                                    } else {
                                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                                    },
                                    border = BorderStroke(
                                        width = if (isSelected) 1.dp else 0.5.dp,
                                        color = if (isSelected) accentColor.copy(alpha = 0.65f) else marketColors.cardBorder
                                    ),
                                    modifier = Modifier
                                        .clickable {
                                            selectedRange = range
                                            fastStore.savePortfolioPnlRangeName(range.name)
                                        }
                                        .testTag("pnl_range_${range.label.lowercase()}")
                                ) {
                                    Text(
                                        text = range.label,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = 9.5.sp,
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                        ),
                                        color = if (isSelected) accentColor else marketColors.subtleText,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }

                        if (series.size >= 2) {
                            Text(
                                text = "${series.first().label} – ${series.last().label}",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                color = marketColors.subtleText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    when {
                        uiState.isLoadingPnlHistory && series.size < 2 -> {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(128.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    CircularProgressIndicator(
                                        strokeWidth = 2.dp,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = "Loading historical P&L curve...",
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                                        color = marketColors.subtleText
                                    )
                                }
                            }
                        }

                        series.size < 2 -> {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(84.dp)
                            ) {
                                Text(
                                    text = "Historical daily candles unavailable for current holdings.",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                    color = marketColors.subtleText
                                )
                            }
                        }

                        else -> {
                            val values = remember(series, displayMode) {
                                series.map { pt ->
                                    val v = if (displayMode == PortfolioPnlDisplayMode.INR) {
                                        pt.cumulativePnl
                                    } else {
                                        pt.cumulativePnlPercent
                                    }
                                    if (v.isFinite()) v else 0.0
                                }
                            }
                            val dateLabels = remember(series) { series.map { it.label } }

                            val firstVal = values.first()
                            val lastVal = values.last()
                            val periodDelta = lastVal - firstVal
                            val peakVal = values.maxOrNull() ?: lastVal
                            val lowVal = values.minOrNull() ?: lastVal

                            // Compact period performance strip
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                PnlStatMiniItem(
                                    label = "${selectedRange.label} Change",
                                    value = formatValueForMode(periodDelta, displayMode),
                                    valueColor = if (periodDelta >= 0.0) marketColors.gain else marketColors.loss,
                                    modifier = Modifier.weight(1f)
                                )
                                PnlStatMiniItem(
                                    label = "Peak",
                                    value = formatValueForMode(peakVal, displayMode),
                                    valueColor = if (peakVal >= 0.0) marketColors.gain else marketColors.loss,
                                    modifier = Modifier.weight(1f)
                                )
                                PnlStatMiniItem(
                                    label = "Low",
                                    value = formatValueForMode(lowVal, displayMode),
                                    valueColor = if (lowVal >= 0.0) marketColors.gain else marketColors.loss,
                                    modifier = Modifier.weight(1f)
                                )
                            }

                            VicoPortfolioPnlChart(
                                values = values,
                                dateLabels = dateLabels,
                                displayMode = displayMode,
                                accentColor = accentColor,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(148.dp)
                                    .testTag("vico_portfolio_pnl_canvas")
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VicoPortfolioPnlChart(
    values: List<Double>,
    dateLabels: List<String>,
    displayMode: PortfolioPnlDisplayMode,
    accentColor: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier
) {
    val marketColors = LocalMarketColors.current
    val modelProducer = remember { CartesianChartModelProducer() }

    LaunchedEffect(values) {
        modelProducer.runTransaction {
            lineSeries {
                series(values)
            }
        }
    }

    val rawMin = values.minOrNull() ?: 0.0
    val rawMax = values.maxOrNull() ?: 0.0
    val span = rawMax - rawMin
    val padding = if (span > 1e-6) {
        span * 0.12
    } else {
        max(abs(rawMax) * 0.15, if (displayMode == PortfolioPnlDisplayMode.INR) 100.0 else 1.0)
    }
    val paddedMin = rawMin - padding
    val paddedMax = rawMax + padding

    val rangeProvider = remember(paddedMin, paddedMax) {
        CartesianLayerRangeProvider.fixed(minY = paddedMin, maxY = paddedMax)
    }

    val endFormatter = remember(displayMode) {
        CartesianValueFormatter { _, value, _ ->
            if (displayMode == PortfolioPnlDisplayMode.INR) {
                formatAxisInr(value)
            } else {
                val sign = if (value > 0.05) "+" else if (value < -0.05) "-" else ""
                String.format(Locale.US, "%s%.1f%%", sign, abs(value))
            }
        }
    }

    val bottomFormatter = remember(dateLabels) {
        CartesianValueFormatter { _, value, _ ->
            dateLabels.getOrNull(value.toInt())?.ifBlank { " " } ?: " "
        }
    }

    val axisLabel = rememberTextComponent(
        color = marketColors.subtleText,
        textSize = 8.5.sp
    )
    val subtleGrid = rememberLineComponent(
        fill = fill(marketColors.cardBorder.copy(alpha = 0.28f)),
        thickness = 0.5.dp
    )
    val zeroBaseline = rememberLineComponent(
        fill = fill(marketColors.subtleText.copy(alpha = 0.5f)),
        thickness = 0.8.dp
    )

    val showZeroLine = 0.0 in paddedMin..paddedMax
    val decorations = remember(zeroBaseline, showZeroLine) {
        if (showZeroLine) {
            listOf(HorizontalLine(y = { 0.0 }, line = zeroBaseline))
        } else {
            emptyList()
        }
    }

    val chart = rememberCartesianChart(
        rememberLineCartesianLayer(
            lineProvider = LineCartesianLayer.LineProvider.series(
                LineCartesianLayer.rememberLine(
                    fill = LineCartesianLayer.LineFill.single(fill(accentColor)),
                    areaFill = LineCartesianLayer.AreaFill.single(fill(accentColor.copy(alpha = 0.15f)))
                )
            ),
            rangeProvider = rangeProvider
        ),
        endAxis = VerticalAxis.rememberEnd(
            label = axisLabel,
            guideline = subtleGrid,
            valueFormatter = endFormatter,
            itemPlacer = VerticalAxis.ItemPlacer.count({ 4 })
        ),
        bottomAxis = HorizontalAxis.rememberBottom(
            label = axisLabel,
            guideline = null,
            valueFormatter = bottomFormatter,
            itemPlacer = HorizontalAxis.ItemPlacer.aligned(spacing = { max(1, dateLabels.size / 4) })
        ),
        decorations = decorations
    )

    CartesianChartHost(
        chart = chart,
        modelProducer = modelProducer,
        scrollState = rememberVicoScrollState(initialScroll = Scroll.Absolute.End),
        zoomState = rememberVicoZoomState(zoomEnabled = true, initialZoom = Zoom.Content),
        modifier = modifier
    )
}

@Composable
private fun PnlStatMiniItem(
    label: String,
    value: String,
    valueColor: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier
) {
    val marketColors = LocalMarketColors.current
    Column(modifier = modifier) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
            color = marketColors.subtleText,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = value,
            style = TabularPriceStyle.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Bold),
            color = valueColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private fun formatValueForMode(value: Double, mode: PortfolioPnlDisplayMode): String {
    return if (mode == PortfolioPnlDisplayMode.INR) {
        formatCompactSignedInr(value)
    } else {
        Formatters.formatSignedPercent(value)
    }
}

private fun formatCompactSignedInr(value: Double): String {
    val sign = if (value >= 0.0) "+" else "-"
    val magnitude = abs(value)
    return when {
        magnitude >= 10_000_000.0 -> String.format(Locale.US, "%s₹%.2fCr", sign, magnitude / 10_000_000.0)
        magnitude >= 100_000.0 -> String.format(Locale.US, "%s₹%.2fL", sign, magnitude / 100_000.0)
        magnitude >= 1_000.0 -> String.format(Locale.US, "%s₹%.1fK", sign, magnitude / 1_000.0)
        else -> String.format(Locale.US, "%s₹%.0f", sign, magnitude)
    }
}

private fun formatAxisInr(value: Double): String {
    val magnitude = abs(value)
    val sign = if (value > 0.5) "+" else if (value < -0.5) "-" else ""
    return when {
        magnitude >= 10_000_000.0 -> String.format(Locale.US, "%s%.1fCr", sign, magnitude / 10_000_000.0)
        magnitude >= 100_000.0 -> String.format(Locale.US, "%s%.1fL", sign, magnitude / 100_000.0)
        magnitude >= 1_000.0 -> String.format(Locale.US, "%s%.1fK", sign, magnitude / 1_000.0)
        else -> String.format(Locale.US, "%s%.0f", sign, magnitude)
    }
}
