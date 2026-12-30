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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import com.example.domain.indicator.BenchmarkPeriodBar
import com.example.domain.indicator.PortfolioAnalyticsSnapshot
import com.example.domain.indicator.PortfolioBenchmarkOption
import com.example.domain.indicator.StockValuationRow
import com.example.domain.model.AiPortfolioReview
import com.example.ui.theme.LocalMarketColors
import com.example.ui.theme.TabularPriceStyle
import com.example.ui.viewmodel.AiPortfolioUiState
import java.util.Locale
import kotlin.math.abs

@Composable
internal fun BenchmarkComparisonSection(
    analytics: PortfolioAnalyticsSnapshot,
    onSelectBenchmark: (PortfolioBenchmarkOption) -> Unit
) {
    val marketColors = LocalMarketColors.current
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PortfolioBenchmarkOption.entries.forEach { option ->
                val selected = analytics.selectedBenchmark == option
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (selected) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                    },
                    border = BorderStroke(
                        width = 0.8.dp,
                        color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.65f) else marketColors.cardBorder
                    ),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(999.dp))
                        .clickable { onSelectBenchmark(option) }
                        .testTag("benchmark_chip_${option.name.lowercase(Locale.US)}")
                ) {
                    Text(
                        text = option.label,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 10.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                        ),
                        color = if (selected) MaterialTheme.colorScheme.primary else marketColors.subtleText,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }
        }

        val maxAbs = remember(analytics.periodBars) {
            analytics.periodBars.flatMap {
                listOfNotNull(it.portfolioReturnPct?.let(::abs), it.benchmarkReturnPct?.let(::abs))
            }.maxOrNull()?.coerceAtLeast(5.0) ?: 10.0
        }

        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            if (!analytics.benchmarkAvailable && analytics.selectedBenchmark == PortfolioBenchmarkOption.SECTOR_INDEX) {
                Text(
                    text = "${analytics.benchmarkDisplayName}: N/A (no cached sectoral index history)",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                    color = marketColors.subtleText
                )
            }
            analytics.periodBars.forEach { bar ->
                BenchmarkPeriodBarRow(
                    bar = bar,
                    maxAbsPct = maxAbs
                )
            }
        }
    }
}

@Composable
private fun BenchmarkPeriodBarRow(
    bar: BenchmarkPeriodBar,
    maxAbsPct: Double
) {
    val marketColors = LocalMarketColors.current
    val portPct = bar.portfolioReturnPct
    val benchPct = bar.benchmarkReturnPct
    val excess = bar.excessReturnPct
    val excessColor = when {
        excess == null -> marketColors.subtleText
        excess >= 0.0 -> marketColors.gain
        else -> marketColors.loss
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("benchmark_bar_${bar.key}"),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = bar.label,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp, fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "Port ${portPct?.let { String.format(Locale.US, "%+.1f%%", it) } ?: "N/A"} vs ${bar.benchmarkLabel} ${benchPct?.let { String.format(Locale.US, "%+.1f%%", it) } ?: "N/A"}",
                style = TabularPriceStyle.copy(fontSize = 9.sp),
                color = marketColors.subtleText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 6.dp)
            )
            Text(
                text = excess?.let { String.format(Locale.US, "%+.1f%%", it) } ?: "N/A",
                style = TabularPriceStyle.copy(fontSize = 9.5.sp, fontWeight = FontWeight.Bold),
                color = excessColor,
                maxLines = 1
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Portfolio horizontal bar
            val portFrac = ((portPct?.let(::abs) ?: 0.0) / maxAbsPct).toFloat().coerceIn(0f, 1f)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(5.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
            ) {
                if (portPct != null) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(portFrac.coerceAtLeast(0.03f))
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(3.dp))
                            .background(if (portPct >= 0.0) marketColors.gain else marketColors.loss)
                    )
                }
            }
            // Benchmark horizontal bar
            val benchFrac = ((benchPct?.let(::abs) ?: 0.0) / maxAbsPct).toFloat().coerceIn(0f, 1f)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(5.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
            ) {
                if (benchPct != null) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(benchFrac.coerceAtLeast(0.03f))
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(3.dp))
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.72f))
                    )
                }
            }
        }
    }
}

@Composable
internal fun ValuationDivergenceTableCard(
    rows: List<StockValuationRow>,
    onRowClick: (String) -> Unit
) {
    if (rows.isEmpty()) return
    val marketColors = LocalMarketColors.current
    var expanded by rememberSaveable("portfolio_valuation_table_expanded") { mutableStateOf(false) }
    val scrollState = rememberScrollState()

    val symWidth = 78.dp
    val colStatus = 80.dp
    val colGap = 44.dp
    val colRoce = 44.dp
    val colScores = 68.dp
    val colPe = 44.dp
    val colIndPe = 48.dp
    val colPeg = 42.dp

    Surface(
        shape = RoundedCornerShape(9.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
        border = BorderStroke(0.75.dp, marketColors.cardBorder),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("portfolio_valuation_table_card")
    ) {
        Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(role = Role.Button) { expanded = !expanded }
                    .padding(vertical = 2.dp)
                    .testTag("portfolio_valuation_table_toggle"),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Valuation & Divergence (${rows.size})",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Icon(
                    imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = if (expanded) "Collapse valuation table" else "Expand valuation table",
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
                        .padding(top = 6.dp)
                ) {
                    // Header row (frozen Symbol left + horizontally scrollable right)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                            .padding(vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TableHeaderCell("Symbol", symWidth, TextAlign.Start, Modifier.padding(horizontal = 6.dp))
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .horizontalScroll(scrollState)
                                .padding(horizontal = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TableHeaderCell("Status", colStatus, TextAlign.Start)
                            TableHeaderCell("G", colGap)
                            TableHeaderCell("ROCE", colRoce)
                            TableHeaderCell("FS/TS/MS", colScores)
                            TableHeaderCell("PE", colPe)
                            TableHeaderCell("Ind PE", colIndPe)
                            TableHeaderCell("PEG", colPeg)
                        }
                    }
                    HorizontalDivider(thickness = 0.6.dp, color = marketColors.cardBorder)

                    rows.forEach { row ->
                        val (stFg, stBg) = divergenceStatusColors(row.status, marketColors)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onRowClick(row.symbol) }
                                .padding(vertical = 5.dp)
                                .testTag("valuation_row_${row.ticker}"),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(
                                modifier = Modifier
                                    .width(symWidth)
                                    .padding(horizontal = 6.dp)
                            ) {
                                Text(
                                    text = row.ticker,
                                    style = TabularPriceStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = row.sector,
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, lineHeight = 10.sp),
                                    color = marketColors.subtleText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .horizontalScroll(scrollState)
                                    .padding(horizontal = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(modifier = Modifier.width(colStatus)) {
                                    Surface(shape = RoundedCornerShape(4.dp), color = stBg) {
                                        Text(
                                            text = row.status.shortLabel,
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontSize = 9.sp,
                                                lineHeight = 11.sp,
                                                fontWeight = FontWeight.Bold
                                            ),
                                            color = stFg,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                                TableValueCell(
                                    text = row.peGapPct?.let { String.format(Locale.US, "%+.0f%%", it) } ?: "N/A",
                                    width = colGap,
                                    color = when {
                                        row.peGapPct == null -> marketColors.subtleText
                                        row.peGapPct > 30.0 -> marketColors.loss
                                        row.peGapPct < -15.0 -> marketColors.gain
                                        else -> MaterialTheme.colorScheme.onSurface
                                    }
                                )
                                TableValueCell(row.rocePct?.let { String.format(Locale.US, "%.0f%%", it) } ?: "N/A", colRoce)
                                val msText = row.msScore?.toString() ?: "—"
                                TableValueCell("${row.fsScore}/${row.tsScore}/$msText", colScores)
                                TableValueCell(row.peRatio?.let { String.format(Locale.US, "%.1f", it) } ?: "N/A", colPe)
                                TableValueCell(row.industryPe?.let { String.format(Locale.US, "%.1f", it) } ?: "N/A", colIndPe)
                                TableValueCell(row.peg?.let { String.format(Locale.US, "%.2f", it) } ?: "N/A", colPeg)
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
private fun TableHeaderCell(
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
        overflow = TextOverflow.Ellipsis,
        modifier = modifier.width(width)
    )
}

@Composable
private fun TableValueCell(
    text: String,
    width: Dp,
    color: Color = MaterialTheme.colorScheme.onSurface
) {
    Text(
        text = text,
        style = TabularPriceStyle.copy(fontSize = 12.sp),
        color = color,
        textAlign = TextAlign.End,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.width(width)
    )
}

@Composable
internal fun PortfolioQuickAiSection(
    analytics: PortfolioAnalyticsSnapshot,
    aiState: AiPortfolioUiState,
    onReviewPortfolioAi: () -> Unit
) {
    val marketColors = LocalMarketColors.current
    var expandedAi by rememberSaveable("portfolio_quick_ai_expanded") { mutableStateOf(false) }
    val isLoading = aiState is AiPortfolioUiState.Loading
    val cachedReview: AiPortfolioReview? = (aiState as? AiPortfolioUiState.Success)?.review

    Surface(
        shape = RoundedCornerShape(9.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("portfolio_quick_ai_section")
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 7.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (analytics.localSummaryLine1.isNotBlank()) analytics.localSummaryLine1 else "Local summary pending holdings",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp, fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (analytics.localSummaryLine2.isNotBlank()) {
                        Text(
                            text = analytics.localSummaryLine2,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                            color = marketColors.subtleText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Spacer(modifier = Modifier.width(6.dp))
                FilledTonalButton(
                    onClick = onReviewPortfolioAi,
                    enabled = !isLoading,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier
                        .height(36.dp)
                        .testTag("portfolio_quick_ai_review_btn")
                ) {
                    if (isLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(12.dp),
                            strokeWidth = 1.8.dp
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = "Run Quick AI Portfolio Review",
                            modifier = Modifier.size(13.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = when {
                            isLoading -> "Running..."
                            cachedReview != null -> "Refresh AI"
                            else -> "Quick AI Review"
                        },
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp, fontWeight = FontWeight.SemiBold),
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }

            if (aiState is AiPortfolioUiState.Error) {
                Text(
                    text = aiState.message,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                    color = marketColors.loss
                )
            }

            if (cachedReview != null) {
                val ts = remember(cachedReview.generatedAtMillis) {
                    formatAnalysisTimestamp(cachedReview.generatedAtMillis)
                }
                HorizontalDivider(thickness = 0.5.dp, color = marketColors.cardBorder.copy(alpha = 0.5f))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .clickable { expandedAi = !expandedAi }
                        .padding(vertical = 1.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "AI Verdict: ${cachedReview.overallHealth}${if (ts.isNotBlank()) " • $ts" else ""}",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp, fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.primary
                    )
                    Icon(
                        imageVector = if (expandedAi) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = if (expandedAi) "Collapse AI Review" else "Expand AI Review",
                        tint = marketColors.subtleText,
                        modifier = Modifier.size(16.dp)
                    )
                }
                if (cachedReview.headline.isNotBlank()) {
                    Text(
                        text = cachedReview.headline,
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 10.sp, lineHeight = 13.5.sp),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = if (expandedAi) Int.MAX_VALUE else 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                AnimatedVisibility(visible = expandedAi) {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        cachedReview.topStrengths.take(3).forEach {
                            Text("• $it", style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp), color = marketColors.gain)
                        }
                        cachedReview.watchouts.take(3).forEach {
                            Text("• $it", style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp), color = marketColors.signalAmber)
                        }
                    }
                }
            }
        }
    }
}
