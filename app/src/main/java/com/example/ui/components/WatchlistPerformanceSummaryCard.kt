package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.automirrored.rounded.ShowChart
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.IntradayStock
import com.example.domain.model.OhlcCandle
import com.example.ui.theme.LocalMarketColors
import com.example.ui.theme.TabularPriceStyle
import com.example.util.MarketHoursUtil
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TreeSet
import kotlin.math.abs

data class WatchlistValuePoint(
    val timestampSec: Long,
    val totalValue: Double
)

data class Watchlist24hPerformance(
    val stockCount: Int,
    val currentTotalValue: Double,
    val baselineValue: Double,
    val changeAmount: Double,
    val changePercent: Double,
    val high24h: Double,
    val low24h: Double,
    val points: List<WatchlistValuePoint>,
    val latestTimestampMillis: Long,
    val topGainerTicker: String?,
    val topGainerChangePct: Double?,
    val topLoserTicker: String?,
    val topLoserChangePct: Double?
)

/**
 * Computes genuine 24-hour total watchlist value performance from the user's real watchlisted
 * stocks and their verified exchange candles / live quote fields. Never generates synthetic prices.
 */
fun computeWatchlist24hPerformance(
    watchlistStocks: List<IntradayStock>
): Watchlist24hPerformance? {
    val validStocks = watchlistStocks.filter { it.lastPrice.isFinite() && it.lastPrice > 0.0 }
    if (validStocks.isEmpty()) return null

    fun baselinePrice(stock: IntradayStock): Double = when {
        stock.previousClose.isFinite() && stock.previousClose > 0.0 -> stock.previousClose
        stock.openPrice.isFinite() && stock.openPrice > 0.0 -> stock.openPrice
        else -> stock.lastPrice
    }

    fun selectIntradayCandles(stock: IntradayStock): List<OhlcCandle> {
        val candidates = listOfNotNull(
            stock.candles.takeIf { it.size >= 2 },
            stock.candlesByTimeframe[ChartTimeframe.M15]?.takeIf { it.size >= 2 },
            stock.candlesByTimeframe[ChartTimeframe.M5]?.takeIf { it.size >= 2 },
            stock.candlesByTimeframe[ChartTimeframe.H1]?.takeIf { it.size >= 2 }
        )
        return candidates.firstOrNull().orEmpty()
            .filter { it.timestampSec > 0L && it.close.isFinite() && it.close > 0.0 }
            .sortedBy { it.timestampSec }
    }

    val candlesPerStock = validStocks.map { stock ->
        stock to selectIntradayCandles(stock)
    }

    val latestCandleTs = candlesPerStock
        .mapNotNull { (_, candles) -> candles.lastOrNull()?.timestampSec }
        .maxOrNull()

    val windowStartSec = latestCandleTs?.let { it - 86_400L } ?: 0L

    val filteredPerStock = candlesPerStock.map { (stock, candles) ->
        val windowed = if (latestCandleTs != null) {
            candles.filter { it.timestampSec >= windowStartSec }.ifEmpty { candles.takeLast(24) }
        } else {
            emptyList()
        }
        stock to windowed
    }

    val allTimestamps = TreeSet<Long>()
    filteredPerStock.forEach { (_, candles) ->
        candles.forEach { allTimestamps.add(it.timestampSec) }
    }

    val sortedTimestamps = allTimestamps.toList()
    val sampledTimestamps = if (sortedTimestamps.size > 48) {
        val step = (sortedTimestamps.size - 1).toDouble() / 47.0
        (0 until 48).map { i ->
            sortedTimestamps[(i * step).toInt().coerceIn(0, sortedTimestamps.lastIndex)]
        }.distinct()
    } else {
        sortedTimestamps
    }

    val currentTotal = validStocks.sumOf { it.lastPrice }
    val baselineTotal = validStocks.sumOf { baselinePrice(it) }
    val changeAmt = currentTotal - baselineTotal
    val changePct = if (baselineTotal > 0.0) (changeAmt / baselineTotal) * 100.0 else 0.0

    val latestUpdatedMillis = validStocks.maxOfOrNull { it.lastUpdatedMillis }
        ?.takeIf { it > 0L }
        ?: (latestCandleTs?.times(1000L) ?: System.currentTimeMillis())

    val rawPoints = mutableListOf<WatchlistValuePoint>()
    if (sampledTimestamps.isNotEmpty()) {
        // Track running close index per stock for O(N + M) evaluation
        val indices = IntArray(filteredPerStock.size)
        val runningClose = DoubleArray(filteredPerStock.size) { i ->
            baselinePrice(filteredPerStock[i].first)
        }
        for (ts in sampledTimestamps) {
            var sum = 0.0
            for (i in filteredPerStock.indices) {
                val candles = filteredPerStock[i].second
                var idx = indices[i]
                while (idx < candles.size && candles[idx].timestampSec <= ts) {
                    runningClose[i] = candles[idx].close
                    idx++
                }
                indices[i] = idx
                sum += runningClose[i]
            }
            if (sum.isFinite() && sum > 0.0) {
                rawPoints.add(WatchlistValuePoint(timestampSec = ts, totalValue = sum))
            }
        }
    }

    // Anchor with real baseline and real current live total when candle series is sparse
    val finalPoints = buildList {
        if (rawPoints.isEmpty()) {
            val endSec = (latestUpdatedMillis / 1000L).coerceAtLeast(86_400L)
            add(WatchlistValuePoint(timestampSec = endSec - 86_400L, totalValue = baselineTotal))
            add(WatchlistValuePoint(timestampSec = endSec, totalValue = currentTotal))
        } else {
            val firstTs = rawPoints.first().timestampSec
            if (rawPoints.size == 1) {
                add(WatchlistValuePoint(timestampSec = firstTs - 3_600L, totalValue = baselineTotal))
            }
            addAll(rawPoints)
            val lastPoint = rawPoints.last()
            val endSec = maxOf(lastPoint.timestampSec, latestUpdatedMillis / 1000L)
            if (abs(lastPoint.totalValue - currentTotal) > 0.01 || endSec > lastPoint.timestampSec + 60L) {
                add(WatchlistValuePoint(timestampSec = endSec, totalValue = currentTotal))
            }
        }
    }

    val high24h = maxOf(currentTotal, baselineTotal, finalPoints.maxOfOrNull { it.totalValue } ?: currentTotal)
    val low24h = minOf(currentTotal, baselineTotal, finalPoints.minOfOrNull { it.totalValue } ?: currentTotal)

    val topGainer = validStocks.maxByOrNull { it.changePercent }
    val topLoser = validStocks.minByOrNull { it.changePercent }

    return Watchlist24hPerformance(
        stockCount = validStocks.size,
        currentTotalValue = currentTotal,
        baselineValue = baselineTotal,
        changeAmount = changeAmt,
        changePercent = changePct,
        high24h = high24h,
        low24h = low24h,
        points = finalPoints,
        latestTimestampMillis = latestUpdatedMillis,
        topGainerTicker = topGainer?.metadata?.ticker,
        topGainerChangePct = topGainer?.changePercent,
        topLoserTicker = topLoser?.metadata?.ticker?.takeIf { validStocks.size > 1 },
        topLoserChangePct = topLoser?.changePercent?.takeIf { validStocks.size > 1 }
    )
}

/**
 * Compact top-of-dashboard summary showing total Watchlist value performance over the last 24 hours
 * using a native Jetpack Compose Canvas line graph (Recharts is web/React-only and unsupported on native Android).
 * Detailed statistics stay collapsed by default and expand on tapping the arrow.
 */
@Composable
fun WatchlistPerformanceSummaryCard(
    watchlistStocks: List<IntradayStock>,
    modifier: Modifier = Modifier
) {
    val perf = remember(watchlistStocks) {
        computeWatchlist24hPerformance(watchlistStocks)
    } ?: return

    val marketColors = LocalMarketColors.current
    val isPositive = perf.changeAmount >= 0.0
    val accentColor = if (isPositive) marketColors.gain else marketColors.loss
    val badgeBg = if (isPositive) marketColors.gainContainer else marketColors.lossContainer
    var expanded by rememberSaveable { mutableStateOf(false) }

    val startTimeLabel = remember(perf.points) {
        perf.points.firstOrNull()?.timestampSec?.let(::formatIstChartTime).orEmpty()
    }
    val endTimeLabel = remember(perf.points) {
        perf.points.lastOrNull()?.timestampSec?.let(::formatIstChartTime).orEmpty()
    }

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, marketColors.cardBorder),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp)
            .testTag("watchlist_24h_summary_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 9.dp, vertical = 6.dp)
        ) {
            // Header row: heading, total watchlist value, 24h delta pill, collapse/expand chevron
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(6.dp))
                    .clickable { expanded = !expanded }
                    .padding(vertical = 1.dp)
                    .testTag("watchlist_24h_expand_toggle"),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ShowChart,
                        contentDescription = "Watchlist 24-hour performance",
                        tint = accentColor,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = "Watchlist 24h (${perf.stockCount})",
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = Formatters.formatInr(perf.currentTotalValue, decimals = 0),
                        style = TabularPriceStyle.copy(
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(5.dp),
                        color = badgeBg
                    ) {
                        val signedAmt = "${if (isPositive) "+" else "-"}₹${Formatters.formatNumber(abs(perf.changeAmount), 0)}"
                        Text(
                            text = "$signedAmt (${Formatters.formatSignedPercent(perf.changePercent)})",
                            style = TabularPriceStyle.copy(
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = accentColor,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.5.dp)
                        )
                    }
                    Icon(
                        imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = if (expanded) {
                            "Collapse watchlist performance details"
                        } else {
                            "Expand watchlist performance details"
                        },
                        tint = marketColors.subtleText,
                        modifier = Modifier.size(17.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            // Compact native Jetpack Compose 24-hour line graph
            Watchlist24hLineGraph(
                points = perf.points,
                baselineValue = perf.baselineValue,
                isPositive = isPositive,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp)
                    .testTag("watchlist_24h_line_graph")
            )

            // Expandable detail breakdown (collapsed by default)
            AnimatedVisibility(
                visible = expanded,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 5.dp)
                        .testTag("watchlist_24h_details_body"),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (startTimeLabel.isNotEmpty() && endTimeLabel.isNotEmpty()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "$startTimeLabel IST",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                color = marketColors.subtleText
                            )
                            Text(
                                text = "$endTimeLabel IST",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                color = marketColors.subtleText
                            )
                        }
                    }

                    HorizontalDivider(color = marketColors.cardBorder.copy(alpha = 0.45f))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        WatchlistMiniStat(
                            label = "Prev Close",
                            value = Formatters.formatInr(perf.baselineValue, 0),
                            modifier = Modifier.weight(1f)
                        )
                        WatchlistMiniStat(
                            label = "24h High",
                            value = Formatters.formatInr(perf.high24h, 0),
                            valueColor = marketColors.gain,
                            modifier = Modifier.weight(1f)
                        )
                        WatchlistMiniStat(
                            label = "24h Low",
                            value = Formatters.formatInr(perf.low24h, 0),
                            valueColor = marketColors.loss,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    if (perf.topGainerTicker != null || perf.topLoserTicker != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            perf.topGainerTicker?.let { gTicker ->
                                val gPct = perf.topGainerChangePct ?: 0.0
                                Text(
                                    text = "Leader: $gTicker (${Formatters.formatSignedPercent(gPct)})",
                                    style = TabularPriceStyle.copy(
                                        fontSize = 9.5.sp,
                                        fontWeight = FontWeight.SemiBold
                                    ),
                                    color = if (gPct >= 0.0) marketColors.gain else marketColors.loss,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            perf.topLoserTicker?.let { lTicker ->
                                val lPct = perf.topLoserChangePct ?: 0.0
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Laggard: $lTicker (${Formatters.formatSignedPercent(lPct)})",
                                    style = TabularPriceStyle.copy(
                                        fontSize = 9.5.sp,
                                        fontWeight = FontWeight.SemiBold
                                    ),
                                    color = if (lPct >= 0.0) marketColors.gain else marketColors.loss,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WatchlistMiniStat(
    label: String,
    value: String,
    valueColor: Color = MaterialTheme.colorScheme.onSurface,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
            color = LocalMarketColors.current.subtleText,
            maxLines = 1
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

@Composable
private fun Watchlist24hLineGraph(
    points: List<WatchlistValuePoint>,
    baselineValue: Double,
    isPositive: Boolean,
    modifier: Modifier = Modifier
) {
    val marketColors = LocalMarketColors.current
    val strokeColor = if (isPositive) marketColors.gain else marketColors.loss
    val baselineColor = marketColors.subtleText.copy(alpha = 0.4f)
    val gridColor = marketColors.cardBorder.copy(alpha = 0.35f)

    Canvas(modifier = modifier) {
        if (points.size < 2) return@Canvas

        val values = points.map { it.totalValue }
        val minVal = minOf(values.min(), baselineValue)
        val maxVal = maxOf(values.max(), baselineValue)
        val span = (maxVal - minVal).coerceAtLeast(0.01)

        val w = size.width
        val h = size.height
        val topPad = h * 0.12f
        val bottomPad = h * 0.12f
        val drawHeight = (h - topPad - bottomPad).coerceAtLeast(1f)

        fun yFor(value: Double): Float {
            val norm = ((value - minVal) / span).toFloat().coerceIn(0f, 1f)
            return topPad + drawHeight * (1f - norm)
        }

        // Subtle horizontal mid-line grid
        drawLine(
            color = gridColor,
            start = Offset(0f, topPad + drawHeight * 0.5f),
            end = Offset(w, topPad + drawHeight * 0.5f),
            strokeWidth = 1f
        )

        // Dashed previous-close baseline reference line
        val baseY = yFor(baselineValue)
        drawLine(
            color = baselineColor,
            start = Offset(0f, baseY),
            end = Offset(w, baseY),
            strokeWidth = 1.5f,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)
        )

        val linePath = Path()
        val fillPath = Path()
        val stepX = w / (points.size - 1).coerceAtLeast(1)

        points.forEachIndexed { idx, pt ->
            val x = idx * stepX
            val y = yFor(pt.totalValue)
            if (idx == 0) {
                linePath.moveTo(x, y)
                fillPath.moveTo(x, h)
                fillPath.lineTo(x, y)
            } else {
                linePath.lineTo(x, y)
                fillPath.lineTo(x, y)
            }
        }
        fillPath.lineTo(w, h)
        fillPath.close()

        drawPath(
            path = fillPath,
            brush = Brush.verticalGradient(
                colors = listOf(
                    strokeColor.copy(alpha = 0.24f),
                    Color.Transparent
                )
            )
        )

        drawPath(
            path = linePath,
            color = strokeColor,
            style = Stroke(
                width = 2.6.dp.toPx(),
                cap = StrokeCap.Round,
                join = StrokeJoin.Round
            )
        )

        val lastX = (points.size - 1) * stepX
        val lastY = yFor(points.last().totalValue)
        drawCircle(
            color = strokeColor.copy(alpha = 0.25f),
            radius = 5.5.dp.toPx(),
            center = Offset(lastX, lastY)
        )
        drawCircle(
            color = strokeColor,
            radius = 2.8.dp.toPx(),
            center = Offset(lastX, lastY)
        )
    }
}

private fun formatIstChartTime(timestampSec: Long): String {
    if (timestampSec <= 0L) return ""
    val fmt = SimpleDateFormat("dd MMM HH:mm", Locale.US).apply {
        timeZone = MarketHoursUtil.IST_TIME_ZONE
    }
    return fmt.format(Date(timestampSec * 1000L))
}
