package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.LocalMarketColors
import com.example.ui.viewmodel.PortfolioHoldingUi
import kotlin.math.abs

enum class HeatmapMetricMode(val label: String) {
    DAILY("Day %"),
    VS_ENTRY("P&L %")
}

enum class PortfolioHeatmapSizingMode(val label: String) {
    EQUAL("Equal"),
    VALUE("By Value")
}

private data class HeatmapTileStyle(
    val background: Color,
    val border: Color,
    val primaryText: Color,
    val secondaryText: Color
)

/**
 * Computes continuous Red-to-Green heatmap intensity for a percentage return.
 * Daily moves saturate around +/-5%, while cumulative returns vs entry price saturate around +/-20%.
 */
private fun resolveHeatmapTileStyle(
    percent: Double,
    maxScalePercent: Double,
    isDarkSurface: Boolean
): HeatmapTileStyle {
    val safePct = if (percent.isFinite()) percent else 0.0
    val intensity = (abs(safePct) / maxScalePercent).coerceIn(0.0, 1.0).toFloat()

    val neutralBg = if (isDarkSurface) Color(0xFF1F2732) else Color(0xFFE7ECF2)
    val neutralBorder = if (isDarkSurface) Color(0xFF334155) else Color(0xFFCBD5E1)

    val gainLight = if (isDarkSurface) Color(0xFF123B2B) else Color(0xFFC8F2DE)
    val gainDeep = if (isDarkSurface) Color(0xFF0E8F5B) else Color(0xFF0A7A4B)

    val lossLight = if (isDarkSurface) Color(0xFF431C22) else Color(0xFFFCD6DA)
    val lossDeep = if (isDarkSurface) Color(0xFFC62839) else Color(0xFFB91C2C)

    val bgColor = when {
        abs(safePct) < 0.05 -> neutralBg
        safePct > 0.0 -> lerp(gainLight, gainDeep, intensity)
        else -> lerp(lossLight, lossDeep, intensity)
    }
    val borderColor = when {
        abs(safePct) < 0.05 -> neutralBorder
        safePct > 0.0 -> lerp(gainDeep.copy(alpha = 0.45f), Color(0xFF34D399), intensity)
        else -> lerp(lossDeep.copy(alpha = 0.45f), Color(0xFFF87171), intensity)
    }

    val useLightText = bgColor.luminance() < 0.42f
    val primaryText = if (useLightText) Color(0xFFF8FAFC) else Color(0xFF0F172A)
    val secondaryText = if (useLightText) Color(0xFFE2E8F0).copy(alpha = 0.86f) else Color(0xFF334155)

    return HeatmapTileStyle(
        background = bgColor,
        border = borderColor,
        primaryText = primaryText,
        secondaryText = secondaryText
    )
}

@Composable
fun PortfolioHeatmapCard(
    holdings: List<PortfolioHoldingUi>,
    onOpenStockChart: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    if (holdings.isEmpty()) return

    val marketColors = LocalMarketColors.current
    val isDarkSurface = MaterialTheme.colorScheme.surface.luminance() < 0.5f || isSystemInDarkTheme()
    var expanded by rememberSaveable { mutableStateOf(true) }
    var modeName by rememberSaveable { mutableStateOf(HeatmapMetricMode.DAILY.name) }
    val mode = remember(modeName) {
        runCatching { HeatmapMetricMode.valueOf(modeName) }.getOrDefault(HeatmapMetricMode.DAILY)
    }

    val sortedTiles = remember(holdings, mode) {
        holdings.sortedByDescending { item ->
            when (mode) {
                HeatmapMetricMode.DAILY -> item.stock?.changePercent ?: 0.0
                HeatmapMetricMode.VS_ENTRY -> item.pnlPercent
            }
        }
    }

    val gainersCount = remember(holdings, mode) {
        holdings.count { item ->
            val pct = when (mode) {
                HeatmapMetricMode.DAILY -> item.stock?.changePercent ?: 0.0
                HeatmapMetricMode.VS_ENTRY -> item.pnlPercent
            }
            pct > 0.05
        }
    }
    val losersCount = remember(holdings, mode) {
        holdings.count { item ->
            val pct = when (mode) {
                HeatmapMetricMode.DAILY -> item.stock?.changePercent ?: 0.0
                HeatmapMetricMode.VS_ENTRY -> item.pnlPercent
            }
            pct < -0.05
        }
    }

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, marketColors.cardBorder),
        modifier = modifier
            .fillMaxWidth()
            .testTag("portfolio_heatmap_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(role = Role.Button) { expanded = !expanded }
                    .testTag("portfolio_heatmap_header"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                        modifier = Modifier.size(28.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.GridView,
                                contentDescription = "Portfolio heatmap",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                    Column {
                        Text(
                            text = "Portfolio Heatmap",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "$gainersCount Up",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = marketColors.gain
                            )
                            Text(
                                text = "•",
                                style = MaterialTheme.typography.labelSmall,
                                color = marketColors.subtleText
                            )
                            Text(
                                text = "$losersCount Down",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = marketColors.loss
                            )
                            Text(
                                text = "• ${holdings.size} Held",
                                style = MaterialTheme.typography.labelSmall,
                                color = marketColors.subtleText
                            )
                        }
                    }
                }

                Icon(
                    imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = if (expanded) "Collapse heatmap" else "Expand heatmap",
                    tint = marketColors.subtleText,
                    modifier = Modifier.size(20.dp)
                )
            }

            AnimatedVisibility(
                visible = expanded,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            HeatmapMetricMode.entries.forEach { option ->
                                val selected = mode == option
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = if (selected) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
                                    },
                                    onClick = { modeName = option.name },
                                    modifier = Modifier.testTag("heatmap_mode_${option.name.lowercase()}")
                                ) {
                                    Text(
                                        text = option.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        color = if (selected) {
                                            MaterialTheme.colorScheme.onPrimary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }

                        Text(
                            text = if (mode == HeatmapMetricMode.DAILY) {
                                "Day % vs Entry"
                            } else {
                                "Total Return vs Entry"
                            },
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = marketColors.subtleText,
                            maxLines = 1
                        )
                    }

                    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                        val columns = when {
                            maxWidth >= 600.dp -> 5
                            maxWidth >= 420.dp -> 4
                            else -> 3
                        }
                        val rows = remember(sortedTiles, columns) {
                            sortedTiles.chunked(columns)
                        }
                        val maxScale = if (mode == HeatmapMetricMode.DAILY) 5.0 else 20.0

                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            rows.forEach { rowItems ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    rowItems.forEach { item ->
                                        val dayPct = item.stock?.changePercent ?: 0.0
                                        val entryPct = item.pnlPercent
                                        val primaryPct = if (mode == HeatmapMetricMode.DAILY) dayPct else entryPct
                                        val secondaryLabel = if (mode == HeatmapMetricMode.DAILY) {
                                            "Entry ${Formatters.formatSignedPercent(entryPct)}"
                                        } else {
                                            "Day ${Formatters.formatSignedPercent(dayPct)}"
                                        }
                                        val tileStyle = resolveHeatmapTileStyle(
                                            percent = primaryPct,
                                            maxScalePercent = maxScale,
                                            isDarkSurface = isDarkSurface
                                        )
                                        val ticker = item.stock?.metadata?.ticker
                                            ?.takeIf { it.isNotBlank() }
                                            ?: item.holding.symbol.substringBefore('.')
                                        val ltp = item.stock?.lastPrice ?: item.holding.avgBuyPrice

                                        Box(
                                            modifier = Modifier
                                                .weight(1f)
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(tileStyle.background)
                                                .border(
                                                    width = 1.dp,
                                                    color = tileStyle.border,
                                                    shape = RoundedCornerShape(10.dp)
                                                )
                                                .clickable(role = Role.Button) {
                                                    onOpenStockChart(item.holding.symbol)
                                                }
                                                .padding(horizontal = 7.dp, vertical = 7.dp)
                                                .testTag("heatmap_tile_${ticker.lowercase()}")
                                        ) {
                                            Column(
                                                verticalArrangement = Arrangement.spacedBy(2.dp),
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Text(
                                                        text = ticker,
                                                        style = MaterialTheme.typography.labelMedium,
                                                        fontWeight = FontWeight.Bold,
                                                        color = tileStyle.primaryText,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                        modifier = Modifier.weight(1f)
                                                    )
                                                }

                                                Text(
                                                    text = Formatters.formatSignedPercent(primaryPct),
                                                    style = MaterialTheme.typography.titleSmall.copy(
                                                        fontSize = 13.sp,
                                                        fontFeatureSettings = "tnum"
                                                    ),
                                                    fontWeight = FontWeight.ExtraBold,
                                                    color = tileStyle.primaryText,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )

                                                Text(
                                                    text = secondaryLabel,
                                                    style = MaterialTheme.typography.labelSmall.copy(
                                                        fontSize = 9.sp,
                                                        lineHeight = 11.sp,
                                                        fontFeatureSettings = "tnum"
                                                    ),
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = tileStyle.secondaryText,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )

                                                if (ltp > 0.0) {
                                                    Text(
                                                        text = Formatters.formatInr(ltp),
                                                        style = MaterialTheme.typography.labelSmall.copy(
                                                            fontSize = 9.sp,
                                                            lineHeight = 11.sp,
                                                            fontFeatureSettings = "tnum"
                                                        ),
                                                        color = tileStyle.secondaryText.copy(alpha = 0.85f),
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    repeat(columns - rowItems.size) {
                                        Spacer(modifier = Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                    }

                    // Intensity legend bar
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val scaleLabel = if (mode == HeatmapMetricMode.DAILY) "5%" else "20%"
                        Text(
                            text = "-$scaleLabel",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                            fontWeight = FontWeight.SemiBold,
                            color = marketColors.loss
                        )
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(6.dp)
                                .clip(CircleShape)
                                .background(
                                    Brush.horizontalGradient(
                                        colors = listOf(
                                            Color(0xFFC62839),
                                            Color(0xFFE07A84),
                                            if (isDarkSurface) Color(0xFF283444) else Color(0xFFDDE3EC),
                                            Color(0xFF47B884),
                                            Color(0xFF0A8F5A)
                                        )
                                    )
                                )
                        )
                        Text(
                            text = "+$scaleLabel",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                            fontWeight = FontWeight.SemiBold,
                            color = marketColors.gain
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Tap tile for chart",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                            color = marketColors.subtleText
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun PortfolioHeatmapControlsBar(
    metricMode: HeatmapMetricMode,
    sizingMode: PortfolioHeatmapSizingMode,
    onSelectMetricMode: (HeatmapMetricMode) -> Unit,
    onSelectSizingMode: (PortfolioHeatmapSizingMode) -> Unit,
    modifier: Modifier = Modifier
) {
    val marketColors = LocalMarketColors.current
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Metric toggle: Day % vs P&L %
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
            border = BorderStroke(1.dp, marketColors.cardBorder)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(2.dp)
            ) {
                HeatmapMetricMode.entries.forEach { entry ->
                    val selected = metricMode == entry
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
                        onClick = { onSelectMetricMode(entry) },
                        modifier = Modifier.testTag("portfolio_grid_metric_${entry.name.lowercase()}")
                    ) {
                        Text(
                            text = entry.label,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }
            }
        }

        // Sizing toggle: Equal Grid vs Value-Sized
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
            border = BorderStroke(1.dp, marketColors.cardBorder)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(2.dp)
            ) {
                PortfolioHeatmapSizingMode.entries.forEach { entry ->
                    val selected = sizingMode == entry
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
                        onClick = { onSelectSizingMode(entry) },
                        modifier = Modifier.testTag("portfolio_grid_sizing_${entry.name.lowercase()}")
                    ) {
                        Text(
                            text = entry.label,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun PortfolioHeatmapTileRow(
    rowItems: List<PortfolioHoldingUi>,
    metricMode: HeatmapMetricMode,
    sizingMode: PortfolioHeatmapSizingMode,
    columns: Int,
    onOpenStockChart: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val isDarkSurface = MaterialTheme.colorScheme.surface.luminance() < 0.5f || isSystemInDarkTheme()
    val maxScale = if (metricMode == HeatmapMetricMode.DAILY) 5.0 else 20.0
    val weights = remember(rowItems, sizingMode) {
        if (sizingMode == PortfolioHeatmapSizingMode.EQUAL) {
            List(rowItems.size) { 1f }
        } else {
            val rawValues = rowItems.map { item ->
                item.currentValue.takeIf { it > 0.0 }
                    ?: item.investedValue.takeIf { it > 0.0 }
                    ?: 1.0
            }
            val avg = rawValues.average().coerceAtLeast(1.0)
            rawValues.map { v -> (v / avg).toFloat().coerceIn(0.72f, 2.0f) }
        }
    }

    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        rowItems.forEachIndexed { idx, item ->
            val stock = item.stock
            val ticker = stock?.metadata?.ticker?.takeIf { it.isNotBlank() }
                ?: item.holding.symbol.substringBefore('.')
            val dayPct = stock?.changePercent ?: 0.0
            val entryPct = item.pnlPercent
            val primaryPct = if (metricMode == HeatmapMetricMode.DAILY) dayPct else entryPct
            val ltp = stock?.lastPrice ?: item.holding.avgBuyPrice
            val tileStyle = resolveHeatmapTileStyle(
                percent = primaryPct,
                maxScalePercent = maxScale,
                isDarkSurface = isDarkSurface
            )
            val tsScore = stock?.technicals?.technicalScore
            val scoreBadgeText = when {
                tsScore != null -> "TS $tsScore"
                stock != null -> "FS ${stock.fundamentalSummary.fundamentalScore}"
                else -> null
            }
            val tileWeight = weights.getOrElse(idx) { 1f }

            Box(
                modifier = Modifier
                    .weight(tileWeight)
                    .clip(RoundedCornerShape(8.dp))
                    .background(tileStyle.background)
                    .border(
                        width = 0.85.dp,
                        color = tileStyle.border,
                        shape = RoundedCornerShape(8.dp)
                    )
                    .clickable(role = Role.Button) {
                        onOpenStockChart(item.holding.symbol)
                    }
                    .padding(horizontal = 5.dp, vertical = 5.dp)
                    .testTag("portfolio_grid_tile_$ticker")
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = ticker,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = tileStyle.primaryText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (scoreBadgeText != null) {
                            Box(
                                modifier = Modifier
                                    .padding(start = 2.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(tileStyle.primaryText.copy(alpha = 0.16f))
                                    .padding(horizontal = 3.dp, vertical = 1.dp)
                            ) {
                                Text(
                                    text = scoreBadgeText,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 8.sp,
                                        lineHeight = 9.sp,
                                        fontWeight = FontWeight.Bold,
                                        fontFeatureSettings = "tnum"
                                    ),
                                    color = tileStyle.primaryText,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }

                    Text(
                        text = Formatters.formatSignedPercent(primaryPct),
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontSize = 12.5.sp,
                            lineHeight = 14.sp,
                            fontFeatureSettings = "tnum"
                        ),
                        fontWeight = FontWeight.ExtraBold,
                        color = tileStyle.primaryText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (ltp > 0.0) {
                            Text(
                                text = Formatters.formatInr(ltp),
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 8.5.sp,
                                    lineHeight = 10.sp,
                                    fontFeatureSettings = "tnum"
                                ),
                                fontWeight = FontWeight.SemiBold,
                                color = tileStyle.secondaryText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        val secondaryPct = if (metricMode == HeatmapMetricMode.DAILY) {
                            if (item.investedValue > 0.0) Formatters.formatSignedPercent(entryPct) else null
                        } else {
                            Formatters.formatSignedPercent(dayPct)
                        }
                        if (secondaryPct != null) {
                            Text(
                                text = secondaryPct,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 8.sp,
                                    lineHeight = 10.sp,
                                    fontFeatureSettings = "tnum"
                                ),
                                color = tileStyle.secondaryText.copy(alpha = 0.85f),
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            }
        }
        if (sizingMode == PortfolioHeatmapSizingMode.EQUAL) {
            repeat((columns - rowItems.size).coerceAtLeast(0)) {
                Spacer(modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
fun PortfolioHeatmapLegendBar(
    metricMode: HeatmapMetricMode,
    modifier: Modifier = Modifier
) {
    val marketColors = LocalMarketColors.current
    val isDarkSurface = MaterialTheme.colorScheme.surface.luminance() < 0.5f || isSystemInDarkTheme()
    val scaleLabel = if (metricMode == HeatmapMetricMode.DAILY) "5%" else "20%"
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = "-$scaleLabel",
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
            fontWeight = FontWeight.SemiBold,
            color = marketColors.loss
        )
        Box(
            modifier = Modifier
                .weight(1f)
                .height(6.dp)
                .clip(CircleShape)
                .background(
                    Brush.horizontalGradient(
                        colors = listOf(
                            Color(0xFFC62839),
                            Color(0xFFE07A84),
                            if (isDarkSurface) Color(0xFF283444) else Color(0xFFDDE3EC),
                            Color(0xFF47B884),
                            Color(0xFF0A8F5A)
                        )
                    )
                )
        )
        Text(
            text = "+$scaleLabel",
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
            fontWeight = FontWeight.SemiBold,
            color = marketColors.gain
        )
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text = "Tap box for full chart",
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
            color = marketColors.subtleText
        )
    }
}
