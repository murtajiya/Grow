package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ShowChart
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.model.OhlcCandle
import com.example.ui.theme.LocalMarketColors
import com.example.ui.theme.TabularPriceStyle
import com.example.ui.viewmodel.PortfolioHoldingUi
import com.example.ui.viewmodel.PortfolioUiState
import com.example.widget.PortfolioWidgetDataStore
import java.util.Locale

data class PeriodPnlTileData(
    val key: String,
    val label: String,
    val pnlInr: Double?,
    val pnlPct: Double?,
    val formattedText: String
) {
    val hasData: Boolean
        get() = pnlInr != null && pnlInr.isFinite() && pnlPct != null && pnlPct.isFinite()
    val isPositive: Boolean
        get() = (pnlInr ?: 0.0) >= 0.0
}

/**
 * Computes real multi-period portfolio P&L (₹ and %) across `1D`, `1W`, `1M`, `3M`, `6M`, `1Y`,
 * and `ALL`. Uses previous close for `1D`, daily OHLC historical anchors for `1W`–`1Y` (never
 * fabricating values or substituting a shorter period when insufficient candle history exists),
 * and actual cost basis (`avgBuyPrice * qty`) for `ALL`.
 */
fun computeMultiPeriodPnlMetrics(
    holdings: List<PortfolioHoldingUi>,
    candlesBySymbol: Map<String, List<OhlcCandle>>,
    totalCurrentValue: Double,
    totalInvestedValue: Double,
    totalPnl: Double,
    totalPnlPercent: Double,
    nowMillis: Long = System.currentTimeMillis()
): List<PeriodPnlTileData> {
    if (holdings.isEmpty()) return emptyList()

    val dayPeriod = computePortfolioPeriodPnlGrowth(
        holdings = holdings,
        candlesBySymbol = candlesBySymbol,
        nowMillis = nowMillis
    )

    fun makeTile(key: String, label: String, inr: Double?, pct: Double?): PeriodPnlTileData {
        val valid = inr != null && inr.isFinite() && pct != null && pct.isFinite()
        val text = if (valid) {
            PortfolioWidgetDataStore.formatSignedCompactInrWithPct(
                amountInr = inr,
                pct = pct,
                pctDecimals = 2
            )
        } else {
            "—"
        }
        return PeriodPnlTileData(
            key = key,
            label = label,
            pnlInr = if (valid) inr else null,
            pnlPct = if (valid) pct else null,
            formattedText = text
        )
    }

    fun computeWindow(daysBack: Long, minCoverageGraceDays: Long): Pair<Double?, Double?> {
        val cutoffSec = (nowMillis - daysBack * 86_400_000L) / 1000L
        val maxAcceptableAnchorSec = (nowMillis - (daysBack - minCoverageGraceDays).coerceAtLeast(1L) * 86_400_000L) / 1000L

        var currentSum = 0.0
        var baseSum = 0.0
        var anchoredCount = 0

        for (item in holdings) {
            val qty = item.holding.quantity
            if (!qty.isFinite() || qty <= 0.0) continue
            val stock = item.stock
            val livePrice = stock?.lastPrice?.takeIf { it.isFinite() && it > 0.0 }
                ?: item.holding.avgBuyPrice.takeIf { it.isFinite() && it > 0.0 }
                ?: continue

            val symKey = item.holding.symbol.uppercase(Locale.US)
            val resolvedSymKey = stock?.metadata?.symbol?.uppercase(Locale.US)
            val candles = candlesBySymbol[symKey]
                ?: resolvedSymKey?.let { candlesBySymbol[it] }
                ?: emptyList()

            var latestBeforeCutoffTs = Long.MIN_VALUE
            var latestBeforeCutoffClose: Double? = null
            var earliestQualifiedTs = Long.MAX_VALUE
            var earliestQualifiedClose: Double? = null

            for (c in candles) {
                if (c.timestampSec <= 0L || !c.close.isFinite() || c.close <= 0.0) continue
                if (c.timestampSec <= cutoffSec && c.timestampSec > latestBeforeCutoffTs) {
                    latestBeforeCutoffTs = c.timestampSec
                    latestBeforeCutoffClose = c.close
                }
                if (c.timestampSec <= maxAcceptableAnchorSec && c.timestampSec < earliestQualifiedTs) {
                    earliestQualifiedTs = c.timestampSec
                    earliestQualifiedClose = c.close
                }
            }

            val anchorClose = latestBeforeCutoffClose ?: earliestQualifiedClose
            if (anchorClose != null && anchorClose > 0.0) {
                currentSum += livePrice * qty
                baseSum += anchorClose * qty
                anchoredCount++
            }
        }

        if (anchoredCount == 0 || baseSum <= 0.0) return null to null
        val diff = currentSum - baseSum
        val pct = (diff / baseSum) * 100.0
        return diff to pct
    }

    val m1 = computeWindow(daysBack = 30L, minCoverageGraceDays = 7L)
    val m3 = computeWindow(daysBack = 90L, minCoverageGraceDays = 18L)
    val m6 = computeWindow(daysBack = 180L, minCoverageGraceDays = 30L)
    val y1 = computeWindow(daysBack = 365L, minCoverageGraceDays = 45L)

    val hasAll = totalInvestedValue.isFinite() && totalInvestedValue > 0.0 &&
        totalCurrentValue.isFinite() && totalPnl.isFinite() && totalPnlPercent.isFinite()

    return listOf(
        makeTile(
            key = "1d",
            label = "1D",
            inr = if (dayPeriod.hasDayData) dayPeriod.dayPnlInr else null,
            pct = if (dayPeriod.hasDayData) dayPeriod.dayPnlPct else null
        ),
        makeTile(
            key = "1w",
            label = "1W",
            inr = dayPeriod.weekPnlInr,
            pct = dayPeriod.weekPnlPct
        ),
        makeTile("1m", "1M", m1.first, m1.second),
        makeTile("3m", "3M", m3.first, m3.second),
        makeTile("6m", "6M", m6.first, m6.second),
        makeTile("1y", "1Y", y1.first, y1.second),
        makeTile(
            key = "all",
            label = "ALL",
            inr = if (hasAll) totalPnl else null,
            pct = if (hasAll) totalPnlPercent else null
        )
    )
}

/**
 * Compact 2-row Performance & P&L card replacing the heavy Cumulative P&L line chart in the
 * Portfolio main scroll. Displays compact signed INR + bracketed `%` for 1D, 1W, 1M, 3M, 6M,
 * 1Y, and ALL simultaneously.
 */
@Composable
fun PortfolioMultiPeriodPnlCard(
    uiState: PortfolioUiState,
    modifier: Modifier = Modifier
) {
    if (uiState.holdings.isEmpty()) return

    val marketColors = LocalMarketColors.current
    val tiles = remember(
        uiState.holdings,
        uiState.pnlHistoryCandlesBySymbol,
        uiState.totalCurrentValue,
        uiState.totalInvested,
        uiState.totalPnl,
        uiState.totalPnlPercent
    ) {
        computeMultiPeriodPnlMetrics(
            holdings = uiState.holdings,
            candlesBySymbol = uiState.pnlHistoryCandlesBySymbol,
            totalCurrentValue = uiState.totalCurrentValue,
            totalInvestedValue = uiState.totalInvested,
            totalPnl = uiState.totalPnl,
            totalPnlPercent = uiState.totalPnlPercent
        )
    }

    if (tiles.isEmpty()) return

    val firstRow = remember(tiles) { tiles.take(4) }
    val secondRow = remember(tiles) { tiles.drop(4) }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, marketColors.cardBorder),
        modifier = modifier
            .fillMaxWidth()
            .testTag("portfolio_multi_period_pnl_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ShowChart,
                        contentDescription = "Performance and P&L",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = "Performance & P&L",
                        style = MaterialTheme.typography.titleSmall.copy(fontSize = 12.5.sp),
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                Text(
                    text = "₹ (%)",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                    color = marketColors.subtleText
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                firstRow.forEach { tile ->
                    PeriodPnlTile(
                        tile = tile,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            if (secondRow.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    secondRow.forEach { tile ->
                        PeriodPnlTile(
                            tile = tile,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PeriodPnlTile(
    tile: PeriodPnlTileData,
    modifier: Modifier = Modifier
) {
    val marketColors = LocalMarketColors.current
    val fgColor = when {
        !tile.hasData -> marketColors.subtleText
        tile.isPositive -> marketColors.gain
        else -> marketColors.loss
    }
    val bgColor = when {
        !tile.hasData -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
        tile.isPositive -> marketColors.gainContainer.copy(alpha = 0.55f)
        else -> marketColors.lossContainer.copy(alpha = 0.55f)
    }

    val valueParts = remember(tile.formattedText) {
        val idx = tile.formattedText.indexOf(" (")
        if (idx > 0) {
            tile.formattedText.substring(0, idx) to tile.formattedText.substring(idx + 1)
        } else {
            tile.formattedText to null
        }
    }

    Surface(
        shape = RoundedCornerShape(8.dp),
        color = bgColor,
        border = BorderStroke(0.6.dp, fgColor.copy(alpha = if (tile.hasData) 0.24f else 0.14f)),
        modifier = modifier.testTag("portfolio_pnl_tile_${tile.key}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 5.dp),
            verticalArrangement = Arrangement.spacedBy(1.dp)
        ) {
            Text(
                text = tile.label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold
                ),
                color = marketColors.subtleText,
                maxLines = 1
            )
            Text(
                text = valueParts.first,
                style = TabularPriceStyle.copy(
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Bold
                ),
                color = fgColor,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = valueParts.second ?: "—",
                style = TabularPriceStyle.copy(
                    fontSize = 9.sp,
                    fontWeight = FontWeight.SemiBold
                ),
                color = if (valueParts.second != null) fgColor.copy(alpha = 0.9f) else marketColors.subtleText.copy(alpha = 0.6f),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
