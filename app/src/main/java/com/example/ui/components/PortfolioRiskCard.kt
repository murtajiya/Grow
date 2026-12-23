package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.LocalMarketColors
import com.example.ui.theme.TabularPriceStyle
import com.example.ui.viewmodel.PortfolioHoldingUi
import java.util.Locale

private data class SectorSlice(
    val sector: String,
    val value: Double,
    val weightPct: Double,
    val color: Color
)

private data class PortfolioRiskMetrics(
    val totalValue: Double,
    val weightedBeta: Double?,
    val betaCoverageCount: Int,
    val totalHoldings: Int,
    val topHoldingSymbol: String,
    val topHoldingPct: Double,
    val top3Pct: Double,
    val weightedDrawdown52WPct: Double?,
    val sectorSlices: List<SectorSlice>
)

private val SECTOR_PALETTE = listOf(
    Color(0xFF00B386),
    Color(0xFF3B82F6),
    Color(0xFFF59E0B),
    Color(0xFF8B5CF6),
    Color(0xFF64748B)
)

@Composable
fun PortfolioRiskAndSectorCard(
    holdings: List<PortfolioHoldingUi>,
    modifier: Modifier = Modifier
) {
    if (holdings.isEmpty()) return
    val marketColors = LocalMarketColors.current

    val metrics = remember(holdings) {
        val positive = holdings.filter { it.currentValue.isFinite() && it.currentValue > 0.0 }
        val totalValue = positive.sumOf { it.currentValue }
        if (totalValue <= 0.0) return@remember null

        var betaWeightSum = 0.0
        var betaValueSum = 0.0
        var betaCount = 0

        var ddWeightSum = 0.0
        var ddValueSum = 0.0

        val sectorValues = LinkedHashMap<String, Double>()
        for (item in positive) {
            val value = item.currentValue
            val stock = item.stock
            val beta = stock?.technicals?.beta?.takeIf { it.isFinite() && it > 0.0 }
            if (beta != null) {
                betaWeightSum += beta * value
                betaValueSum += value
                betaCount++
            }
            if (stock != null && stock.week52High > 0.0 && stock.downFrom52WHighPercent.isFinite()) {
                ddWeightSum += stock.downFrom52WHighPercent.coerceAtLeast(0.0) * value
                ddValueSum += value
            }
            val rawSector = stock?.metadata?.sector?.trim().orEmpty()
            val sector = if (rawSector.isNotBlank() && !rawSector.equals("Unknown", ignoreCase = true)) {
                rawSector
            } else {
                "Other"
            }
            sectorValues[sector] = (sectorValues[sector] ?: 0.0) + value
        }

        val sortedByVal = positive.sortedByDescending { it.currentValue }
        val topHolding = sortedByVal.firstOrNull()
        val topTicker = topHolding?.let {
            it.stock?.metadata?.ticker?.takeIf { t -> t.isNotBlank() }
                ?: it.holding.symbol.substringBefore('.')
        } ?: "—"
        val topHoldingPct = ((topHolding?.currentValue ?: 0.0) / totalValue) * 100.0
        val top3Pct = (sortedByVal.take(3).sumOf { it.currentValue } / totalValue) * 100.0

        val sortedSectors = sectorValues.entries.sortedByDescending { it.value }
        val top4 = sortedSectors.take(4)
        val remainderVal = sortedSectors.drop(4).sumOf { it.value }
        val slices = buildList {
            top4.forEachIndexed { idx, entry ->
                add(
                    SectorSlice(
                        sector = entry.key,
                        value = entry.value,
                        weightPct = (entry.value / totalValue) * 100.0,
                        color = SECTOR_PALETTE[idx % (SECTOR_PALETTE.size - 1)]
                    )
                )
            }
            if (remainderVal > 0.0) {
                add(
                    SectorSlice(
                        sector = "Other",
                        value = remainderVal,
                        weightPct = (remainderVal / totalValue) * 100.0,
                        color = SECTOR_PALETTE.last()
                    )
                )
            }
        }

        PortfolioRiskMetrics(
            totalValue = totalValue,
            weightedBeta = if (betaValueSum > 0.0) betaWeightSum / betaValueSum else null,
            betaCoverageCount = betaCount,
            totalHoldings = positive.size,
            topHoldingSymbol = topTicker,
            topHoldingPct = topHoldingPct,
            top3Pct = top3Pct,
            weightedDrawdown52WPct = if (ddValueSum > 0.0) ddWeightSum / ddValueSum else null,
            sectorSlices = slices
        )
    } ?: return

    val beta = metrics.weightedBeta
    val (betaLabel, betaColor, betaContainer) = when {
        beta == null -> Triple("PENDING", marketColors.subtleText, MaterialTheme.colorScheme.surfaceVariant)
        beta < 0.8 -> Triple("DEFENSIVE", marketColors.gain, marketColors.gainContainer)
        beta <= 1.25 -> Triple("BALANCED", MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f))
        else -> Triple("AGGRESSIVE", marketColors.loss, marketColors.lossContainer)
    }

    val (concLabel, concColor) = when {
        metrics.topHoldingPct >= 35.0 || metrics.top3Pct >= 75.0 -> "High" to marketColors.loss
        metrics.topHoldingPct >= 20.0 || metrics.top3Pct >= 55.0 -> "Moderate" to Color(0xFFF59E0B)
        else -> "Low" to marketColors.gain
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, marketColors.cardBorder),
        modifier = modifier
            .fillMaxWidth()
            .testTag("portfolio_risk_sector_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Header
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
                        contentDescription = "Portfolio risk profile",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "Risk, Beta & Sector Exposure",
                        style = MaterialTheme.typography.titleSmall.copy(fontSize = 13.sp),
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = betaContainer
                ) {
                    Text(
                        text = betaLabel,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, letterSpacing = 0.4.sp),
                        fontWeight = FontWeight.Bold,
                        color = betaColor,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }

            // 3 compact KPI tiles: Weighted Beta, Concentration, Avg 52W High Drawdown
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                RiskMetricBox(
                    label = "Weighted β",
                    value = beta?.let { String.format(Locale.US, "%.2f", it) } ?: "—",
                    sublabel = if (metrics.betaCoverageCount > 0) {
                        "${metrics.betaCoverageCount}/${metrics.totalHoldings} stocks"
                    } else {
                        "No beta data"
                    },
                    valueColor = betaColor,
                    modifier = Modifier.weight(1f)
                )
                RiskMetricBox(
                    label = "Concentration",
                    value = String.format(Locale.US, "%.0f%%", metrics.topHoldingPct),
                    sublabel = "${metrics.topHoldingSymbol} • $concLabel",
                    valueColor = concColor,
                    modifier = Modifier.weight(1f)
                )
                RiskMetricBox(
                    label = "52W High Gap",
                    value = metrics.weightedDrawdown52WPct?.let {
                        String.format(Locale.US, "−%.1f%%", it)
                    } ?: "—",
                    sublabel = "Top 3: ${String.format(Locale.US, "%.0f%%", metrics.top3Pct)}",
                    valueColor = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
            }

            // Beta position scale bar (0.3 .. 1.8)
            if (beta != null) {
                val trackBg = MaterialTheme.colorScheme.surfaceVariant
                val gainC = marketColors.gain
                val primaryC = MaterialTheme.colorScheme.primary
                val lossC = marketColors.loss
                val clamped = ((beta - 0.3) / 1.5).toFloat().coerceIn(0f, 1f)
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(10.dp)
                    ) {
                        val cy = size.height / 2f
                        val w = size.width
                        val barH = 4.dp.toPx()
                        // Defensive zone (0.3 - 0.8)
                        val x08 = ((0.8f - 0.3f) / 1.5f) * w
                        val x125 = ((1.25f - 0.3f) / 1.5f) * w
                        drawLine(trackBg, Offset(0f, cy), Offset(w, cy), strokeWidth = barH, cap = StrokeCap.Round)
                        drawLine(gainC.copy(alpha = 0.65f), Offset(0f, cy), Offset(x08, cy), strokeWidth = barH, cap = StrokeCap.Round)
                        drawLine(primaryC.copy(alpha = 0.65f), Offset(x08, cy), Offset(x125, cy), strokeWidth = barH)
                        drawLine(lossC.copy(alpha = 0.65f), Offset(x125, cy), Offset(w, cy), strokeWidth = barH, cap = StrokeCap.Round)
                        val markerX = clamped * w
                        drawCircle(Color.White, radius = 4.5.dp.toPx(), center = Offset(markerX, cy))
                        drawCircle(betaColor, radius = 3.dp.toPx(), center = Offset(markerX, cy))
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "0.3 Defensive",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp),
                            color = marketColors.subtleText
                        )
                        Text(
                            text = "1.0 Market",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp),
                            color = marketColors.subtleText
                        )
                        Text(
                            text = "1.8 High β",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp),
                            color = marketColors.subtleText
                        )
                    }
                }
            }

            // Sector Exposure stacked horizontal bar + legend
            if (metrics.sectorSlices.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(
                        text = "Sector Exposure",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        fontWeight = FontWeight.SemiBold,
                        color = marketColors.subtleText
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                    ) {
                        metrics.sectorSlices.forEach { slice ->
                            val frac = (slice.weightPct / 100.0).toFloat().coerceAtLeast(0.02f)
                            Box(
                                modifier = Modifier
                                    .weight(frac)
                                    .fillMaxHeight()
                                    .background(slice.color)
                            )
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        metrics.sectorSlices.forEach { slice ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(7.dp)
                                            .clip(CircleShape)
                                            .background(slice.color)
                                    )
                                    Text(
                                        text = slice.sector,
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "${String.format(Locale.US, "%.1f%%", slice.weightPct)} · ${com.example.widget.PortfolioWidgetDataStore.formatCompactInr(slice.value)}",
                                    style = TabularPriceStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
                                    color = marketColors.subtleText,
                                    maxLines = 1,
                                    softWrap = false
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
private fun RiskMetricBox(
    label: String,
    value: String,
    sublabel: String,
    valueColor: Color,
    modifier: Modifier = Modifier
) {
    val marketColors = LocalMarketColors.current
    Surface(
        shape = RoundedCornerShape(9.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(1.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                color = marketColors.subtleText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = value,
                style = TabularPriceStyle.copy(fontSize = 13.5.sp, fontWeight = FontWeight.Bold),
                color = valueColor,
                maxLines = 1,
                softWrap = false
            )
            Text(
                text = sublabel,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp),
                color = marketColors.subtleText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
