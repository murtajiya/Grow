package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.repository.QuoteHub
import com.example.domain.indicator.PortfolioBenchmarkOption
import com.example.domain.indicator.RelativeBenchmarkMode
import com.example.domain.indicator.RelativePerformanceRow
import com.example.domain.indicator.RelativePeriodReturns
import com.example.domain.indicator.RelativePortfolioSummary
import com.example.domain.indicator.ValuationDivergenceStatus
import com.example.ui.theme.LocalMarketColors
import com.example.ui.theme.MarketColors
import com.example.ui.theme.TabularPriceStyle
import java.util.Locale
import kotlin.math.abs

@Composable
internal fun RelativePerformanceTableCard(
    rows: List<RelativePerformanceRow>,
    portfolioSummary: RelativePortfolioSummary?,
    selectedBenchmark: PortfolioBenchmarkOption,
    onRowClick: (String) -> Unit
) {
    if (rows.isEmpty()) return
    val marketColors = LocalMarketColors.current
    var expanded by rememberSaveable("portfolio_rel_perf_expanded") { mutableStateOf(true) }
    var mode by rememberSaveable("portfolio_rel_perf_mode") {
        mutableStateOf(
            if (selectedBenchmark == PortfolioBenchmarkOption.SECTOR_INDEX) {
                RelativeBenchmarkMode.VS_SECTOR
            } else {
                RelativeBenchmarkMode.VS_NIFTY_50
            }
        )
    }

    // Sync with the top benchmark toggle when user switches between Nifty 50 and Sector Index.
    LaunchedEffect(selectedBenchmark) {
        when (selectedBenchmark) {
            PortfolioBenchmarkOption.NIFTY_50 -> mode = RelativeBenchmarkMode.VS_NIFTY_50
            PortfolioBenchmarkOption.SECTOR_INDEX -> mode = RelativeBenchmarkMode.VS_SECTOR
            PortfolioBenchmarkOption.SENSEX -> Unit
        }
    }

    val liveQuotes by QuoteHub.sharedLiveQuotes.collectAsStateWithLifecycle()
    val scrollState = rememberScrollState()

    // Exact tight column widths so Symbol | Verdict | 1D | 1W | 1M | 3M | 6M | 1Y fit cleanly with zero right-edge clipping.
    val symWidth = 80.dp
    val colVerdict = 68.dp
    val col1D = 46.dp
    val col1W = 46.dp
    val col1M = 48.dp
    val col3M = 48.dp
    val col6M = 48.dp
    val col1Y = 48.dp
    val colGap = 4.dp

    val hasAnyBenchData = rows.any { row ->
        val r = when (mode) {
            RelativeBenchmarkMode.VS_NIFTY_50 -> row.vsNifty
            RelativeBenchmarkMode.VS_SECTOR -> row.vsSector
            RelativeBenchmarkMode.VS_INDUSTRY -> row.vsIndustry
        }
        r.d1 != null || r.w1 != null || r.m1 != null || r.m3 != null || r.m6 != null || r.y1 != null
    }

    // Compute live weighted 1D excess across holdings once per tick without recomputing 1W–1Y.
    val liveExcessBySymbol = HashMap<String, Double>(rows.size)
    var livePortNum = 0.0
    var livePortDen = 0.0
    for (row in rows) {
        val baseReturns = when (mode) {
            RelativeBenchmarkMode.VS_NIFTY_50 -> row.vsNifty
            RelativeBenchmarkMode.VS_SECTOR -> row.vsSector
            RelativeBenchmarkMode.VS_INDUSTRY -> row.vsIndustry
        }
        val symKey = row.symbol.uppercase(Locale.US)
        val liveD1 = liveQuotes[symKey]?.changePct?.takeIf { it.isFinite() }
            ?: liveQuotes[row.ticker.uppercase(Locale.US)]?.changePct?.takeIf { it.isFinite() }
        val benchD1 = when (mode) {
            RelativeBenchmarkMode.VS_NIFTY_50 -> row.benchNiftyD1
            RelativeBenchmarkMode.VS_SECTOR -> row.benchSectorD1
            RelativeBenchmarkMode.VS_INDUSTRY -> row.benchIndustryD1
        }
        val excessD1 = if (liveD1 != null && benchD1 != null) {
            liveD1 - benchD1
        } else {
            baseReturns.d1
        }
        if (excessD1 != null && excessD1.isFinite()) {
            liveExcessBySymbol[row.symbol] = excessD1
            if (row.weightPct > 0.0) {
                livePortNum += excessD1 * row.weightPct
                livePortDen += row.weightPct
            }
        }
    }

    Surface(
        shape = RoundedCornerShape(9.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
        border = BorderStroke(0.75.dp, marketColors.cardBorder),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("portfolio_rel_perf_table_card")
    ) {
        Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(role = Role.Button) { expanded = !expanded }
                    .padding(vertical = 2.dp)
                    .testTag("portfolio_rel_perf_table_toggle"),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Relative Performance (1D–1Y)",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Icon(
                    imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = if (expanded) "Collapse relative performance table" else "Expand relative performance table",
                    tint = marketColors.subtleText,
                    modifier = Modifier.size(18.dp)
                )
            }

            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically(tween(180)) + fadeIn(tween(150)),
                exit = shrinkVertically(tween(160)) + fadeOut(tween(130))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    // Slim toggle strip: vs Nifty 50 | vs Sector | vs Industry
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RelativeBenchmarkMode.entries.forEach { option ->
                            val active = mode == option
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = if (active) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                                },
                                border = BorderStroke(
                                    0.75.dp,
                                    if (active) MaterialTheme.colorScheme.primary else marketColors.cardBorder
                                ),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(999.dp))
                                    .clickable(role = Role.Tab) { mode = option }
                                    .testTag("rel_perf_mode_${option.name.lowercase(Locale.US)}")
                            ) {
                                Text(
                                    text = option.label,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 10.5.sp,
                                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
                                    ),
                                    color = if (active) {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    } else {
                                        marketColors.subtleText
                                    },
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }

                    if (!hasAnyBenchData) {
                        val missingMsg = when (mode) {
                            RelativeBenchmarkMode.VS_NIFTY_50 -> "Nifty 50 cached candle history unavailable."
                            RelativeBenchmarkMode.VS_SECTOR -> "Cached index history unavailable — using Nifty 50 fallback."
                            RelativeBenchmarkMode.VS_INDUSTRY -> "Insufficient industry peers in cache — showing N/A."
                        }
                        Text(
                            text = missingMsg,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = marketColors.subtleText,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                        )
                    }

                    // Header row (frozen Symbol left + horizontally scrollable Verdict, 1D..1Y right)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                            .padding(vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RelHeaderCell("Symbol", symWidth, TextAlign.Start, Modifier.padding(start = 4.dp, end = 4.dp))
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .horizontalScroll(scrollState)
                                .padding(start = 2.dp, end = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(colGap),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RelHeaderCell("Verdict", colVerdict, TextAlign.Start)
                            RelHeaderCell("1D", col1D)
                            RelHeaderCell("1W", col1W)
                            RelHeaderCell("1M", col1M)
                            RelHeaderCell("3M", col3M)
                            RelHeaderCell("6M", col6M)
                            RelHeaderCell("1Y", col1Y)
                        }
                    }
                    HorizontalDivider(thickness = 0.75.dp, color = marketColors.cardBorder)

                    // Pinned OVERALL (PORT) weighted summary row right below header & above stock rows
                    if (portfolioSummary != null) {
                        val portBase = when (mode) {
                            RelativeBenchmarkMode.VS_NIFTY_50 -> portfolioSummary.vsNifty
                            RelativeBenchmarkMode.VS_SECTOR -> portfolioSummary.vsSector
                            RelativeBenchmarkMode.VS_INDUSTRY -> portfolioSummary.vsIndustry
                        }
                        val portD1 = if (livePortDen > 0.0) livePortNum / livePortDen else portBase.d1
                        val (portVerdictLabel, portVerdictFg, portVerdictBg) =
                            resolvePortfolioVerdict(portBase, portD1, marketColors)
                        val portSubLabel = when (mode) {
                            RelativeBenchmarkMode.VS_NIFTY_50 -> "vs Nifty 50"
                            RelativeBenchmarkMode.VS_SECTOR -> "vs Sector Idx"
                            RelativeBenchmarkMode.VS_INDUSTRY -> "vs Industry"
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f))
                                .padding(vertical = 6.dp)
                                .testTag("rel_perf_row_overall_portfolio"),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(
                                modifier = Modifier
                                    .width(symWidth)
                                    .padding(start = 4.dp, end = 4.dp)
                            ) {
                                Text(
                                    text = "OVERALL",
                                    style = TabularPriceStyle.copy(fontSize = 11.5.sp, fontWeight = FontWeight.ExtraBold),
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "(PORT) • $portSubLabel",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp, lineHeight = 9.5.sp),
                                    color = marketColors.subtleText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .horizontalScroll(scrollState)
                                    .padding(start = 2.dp, end = 12.dp),
                                horizontalArrangement = Arrangement.spacedBy(colGap),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                VerdictPillCell(portVerdictLabel, portVerdictFg, portVerdictBg, colVerdict)
                                RelExcessCell(portD1, col1D)
                                RelExcessCell(portBase.w1, col1W)
                                RelExcessCell(portBase.m1, col1M)
                                RelExcessCell(portBase.m3, col3M)
                                RelExcessCell(portBase.m6, col6M)
                                RelExcessCell(portBase.y1, col1Y)
                            }
                        }
                        HorizontalDivider(thickness = 0.9.dp, color = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
                    }

                    rows.forEach { row ->
                        val baseReturns = when (mode) {
                            RelativeBenchmarkMode.VS_NIFTY_50 -> row.vsNifty
                            RelativeBenchmarkMode.VS_SECTOR -> row.vsSector
                            RelativeBenchmarkMode.VS_INDUSTRY -> row.vsIndustry
                        }
                        val excessD1 = liveExcessBySymbol[row.symbol] ?: baseReturns.d1
                        val (verdictLabel, verdictFg, verdictBg) =
                            resolveStockVerdict(row.verdictStatus, marketColors)
                        val subLabel = when (mode) {
                            RelativeBenchmarkMode.VS_SECTOR -> "vs ${row.sectorBenchmarkLabel}"
                            RelativeBenchmarkMode.VS_NIFTY_50 -> "vs Nifty 50"
                            RelativeBenchmarkMode.VS_INDUSTRY -> row.sector
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onRowClick(row.symbol) }
                                .padding(vertical = 5.dp)
                                .testTag("rel_perf_row_${row.ticker}"),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(
                                modifier = Modifier
                                    .width(symWidth)
                                    .padding(start = 4.dp, end = 4.dp)
                            ) {
                                Text(
                                    text = row.ticker,
                                    style = TabularPriceStyle.copy(fontSize = 11.5.sp, fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = subLabel,
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp, lineHeight = 9.5.sp),
                                    color = marketColors.subtleText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .horizontalScroll(scrollState)
                                    .padding(start = 2.dp, end = 12.dp),
                                horizontalArrangement = Arrangement.spacedBy(colGap),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                VerdictPillCell(verdictLabel, verdictFg, verdictBg, colVerdict)
                                RelExcessCell(excessD1, col1D)
                                RelExcessCell(baseReturns.w1, col1W)
                                RelExcessCell(baseReturns.m1, col1M)
                                RelExcessCell(baseReturns.m3, col3M)
                                RelExcessCell(baseReturns.m6, col6M)
                                RelExcessCell(baseReturns.y1, col1Y)
                            }
                        }
                        HorizontalDivider(thickness = 0.5.dp, color = marketColors.cardBorder.copy(alpha = 0.45f))
                    }
                }
            }
        }
    }
}

@Composable
private fun resolveStockVerdict(
    status: ValuationDivergenceStatus,
    marketColors: MarketColors
): Triple<String, Color, Color> {
    val (fg, bg) = divergenceStatusColors(status, marketColors)
    val label = when (status) {
        ValuationDivergenceStatus.LEADER -> "Leader"
        ValuationDivergenceStatus.BALANCED -> "Fair"
        ValuationDivergenceStatus.STRETCHED -> "Stretched"
        ValuationDivergenceStatus.TRAP -> "Trap"
        ValuationDivergenceStatus.FUND_STRONG_TREND_WEAK -> "Fund↑/T↓"
        ValuationDivergenceStatus.UNAVAILABLE -> "N/A"
    }
    return Triple(label, fg, bg)
}

@Composable
private fun resolvePortfolioVerdict(
    returns: RelativePeriodReturns,
    liveD1: Double?,
    marketColors: MarketColors
): Triple<String, Color, Color> {
    val neutralBg = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
    val sample = listOfNotNull(returns.m1, returns.m3, returns.m6, returns.y1)
        .ifEmpty { listOfNotNull(liveD1, returns.w1) }
    if (sample.isEmpty()) {
        return Triple("N/A", marketColors.subtleText, neutralBg)
    }
    val avg = sample.average()
    return when {
        avg >= 2.0 -> Triple("Leader", marketColors.strongGain, marketColors.strongGainContainer)
        avg <= -2.0 -> Triple("Lagging", marketColors.loss, marketColors.lossContainer)
        else -> Triple("Fair", marketColors.subtleText, neutralBg)
    }
}

@Composable
private fun VerdictPillCell(
    label: String,
    fg: Color,
    bg: Color,
    width: Dp
) {
    Box(
        modifier = Modifier.width(width),
        contentAlignment = Alignment.CenterStart
    ) {
        Surface(shape = RoundedCornerShape(4.dp), color = bg) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Bold,
                    lineHeight = 11.sp
                ),
                color = fg,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
            )
        }
    }
}

@Composable
private fun RelHeaderCell(
    text: String,
    width: Dp,
    align: TextAlign = TextAlign.End,
    modifier: Modifier = Modifier
) {
    val marketColors = LocalMarketColors.current
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold),
        color = marketColors.subtleText,
        textAlign = align,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Clip,
        modifier = modifier.width(width)
    )
}

@Composable
private fun RelExcessCell(
    valuePct: Double?,
    width: Dp
) {
    val marketColors = LocalMarketColors.current
    val normalized = valuePct?.let { if (abs(it) < 0.05) 0.0 else it }
    val text = normalized?.let {
        when {
            abs(it) >= 100.0 -> String.format(Locale.US, "%+.0f%%", it)
            it == 0.0 -> "0.0%"
            else -> String.format(Locale.US, "%+.1f%%", it)
        }
    } ?: "N/A"
    val color = when {
        normalized == null -> marketColors.subtleText
        normalized > 0.0 -> marketColors.gain
        normalized < 0.0 -> marketColors.loss
        else -> MaterialTheme.colorScheme.onSurface
    }
    Text(
        text = text,
        style = TabularPriceStyle.copy(
            fontSize = 11.5.sp,
            fontWeight = if (normalized != null) FontWeight.Bold else FontWeight.Normal
        ),
        color = color,
        textAlign = TextAlign.End,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Clip,
        modifier = Modifier.width(width)
    )
}
