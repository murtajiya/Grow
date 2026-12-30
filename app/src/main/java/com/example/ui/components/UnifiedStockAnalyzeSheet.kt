package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ShowChart
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.indicator.StockValuationRow
import com.example.domain.indicator.ValuationDivergenceStatus
import com.example.domain.model.QuickAiTake
import com.example.ui.theme.LocalMarketColors
import com.example.ui.theme.MarketColors
import com.example.ui.theme.TabularPriceStyle
import com.example.ui.viewmodel.QuickAiUiState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
internal fun divergenceStatusColors(
    status: ValuationDivergenceStatus,
    marketColors: MarketColors
): Pair<Color, Color> = when (status) {
    ValuationDivergenceStatus.LEADER -> marketColors.strongGain to marketColors.strongGainContainer
    ValuationDivergenceStatus.FUND_STRONG_TREND_WEAK -> MaterialTheme.colorScheme.primary to MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
    ValuationDivergenceStatus.STRETCHED -> marketColors.signalAmber to marketColors.signalAmberContainer
    ValuationDivergenceStatus.TRAP -> marketColors.loss to marketColors.lossContainer
    ValuationDivergenceStatus.BALANCED -> marketColors.subtleText to MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
    ValuationDivergenceStatus.UNAVAILABLE -> marketColors.subtleText to MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
}

internal fun formatAnalysisTimestamp(millis: Long): String {
    if (millis <= 0L) return ""
    val ageMs = (System.currentTimeMillis() - millis).coerceAtLeast(0L)
    return when {
        ageMs < 60_000L -> "Just now"
        ageMs < 3_600_000L -> "${ageMs / 60_000L}m ago"
        ageMs < 86_400_000L -> "${ageMs / 3_600_000L}h ago"
        else -> {
            val fmt = SimpleDateFormat("dd MMM, HH:mm", Locale.US).apply {
                timeZone = com.example.util.MarketHoursUtil.IST_TIME_ZONE
            }
            fmt.format(Date(millis))
        }
    }
}

private enum class AnalyzeSheetTab(val label: String) {
    OVERVIEW("Overview"),
    TECHNICAL("Technical"),
    VG_MTF("VG-MTF"),
    RELATIVE("Relative"),
    VALUATION("Valuation"),
    PEERS("Peers"),
    RISK("Risk")
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun UnifiedStockAnalyzeSheet(
    row: StockValuationRow,
    ltp: Double?,
    changePct: Double?,
    pnlPct: Double?,
    quickAiState: QuickAiUiState,
    onRunQuickAi: () -> Unit,
    onOpenChart: (String) -> Unit,
    onDismiss: () -> Unit,
    relativeRow: com.example.domain.indicator.RelativePerformanceRow? = null,
    lastUpdatedMillis: Long = 0L,
    isFromCache: Boolean = true,
    exchangeTimestampMillis: Long = 0L
) {
    val marketColors = LocalMarketColors.current
    val context = androidx.compose.ui.platform.LocalContext.current
    val store = remember(context) { com.example.data.local.FastLocalStateStore(context.applicationContext) }
    androidx.compose.runtime.LaunchedEffect(store) {
        com.example.data.repository.UnifiedVolumeGainerEngine.attachPreferencesStore(store)
    }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val (statusFg, statusBg) = divergenceStatusColors(row.status, marketColors)
    var activeTab by androidx.compose.runtime.saveable.rememberSaveable("analyze_sheet_tab_${row.symbol}") {
        androidx.compose.runtime.mutableStateOf(AnalyzeSheetTab.OVERVIEW)
    }
    val atomicSnapshot by com.example.data.repository.AtomicMarketSnapshotHub.snapshot.collectAsStateWithLifecycle()
    val globalVgTf by com.example.data.repository.UnifiedVolumeGainerEngine.globalTimeframe.collectAsStateWithLifecycle()
    val freshnessBadge = remember(lastUpdatedMillis, isFromCache, exchangeTimestampMillis) {
        com.example.domain.indicator.FreshnessStatusBadge.fromTimestamps(
            lastUpdatedMillis = lastUpdatedMillis,
            isFromCache = isFromCache,
            exchangeTimestampMillis = exchangeTimestampMillis
        )
    }
    val activeQuickTake: QuickAiTake? = when (quickAiState) {
        is QuickAiUiState.Success -> quickAiState.take
        is QuickAiUiState.Loading -> quickAiState.cachedTake
        is QuickAiUiState.Error -> quickAiState.cachedTake
        is QuickAiUiState.Idle -> quickAiState.cachedTake
    }
    val isAiLoading = quickAiState is QuickAiUiState.Loading

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 10.dp, bottom = 4.dp)
                    .width(36.dp)
                    .height(4.dp)
                    .background(marketColors.cardBorder, RoundedCornerShape(2.dp))
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 14.dp, vertical = 6.dp)
                .testTag("unified_analyze_sheet_${row.ticker}"),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = row.ticker,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Surface(shape = RoundedCornerShape(5.dp), color = statusBg) {
                            Text(
                                text = row.status.label,
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                                fontWeight = FontWeight.Bold,
                                color = statusFg,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                        FreshnessBadgePill(freshnessBadge)
                    }
                    Text(
                        text = "${row.companyName} • ${row.sector}",
                        style = MaterialTheme.typography.labelSmall,
                        color = marketColors.subtleText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (ltp != null && ltp > 0.0) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.padding(top = 2.dp)
                        ) {
                            Text(
                                text = Formatters.formatInr(ltp),
                                style = TabularPriceStyle.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            if (changePct != null && changePct.isFinite()) {
                                val c = if (changePct >= 0.0) marketColors.gain else marketColors.loss
                                Text(
                                    text = "1D ${Formatters.formatSignedPercent(changePct)}",
                                    style = TabularPriceStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                                    color = c
                                )
                            }
                            if (pnlPct != null && pnlPct.isFinite()) {
                                val c = if (pnlPct >= 0.0) marketColors.gain else marketColors.loss
                                Text(
                                    text = "P&L ${Formatters.formatSignedPercent(pnlPct)}",
                                    style = TabularPriceStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                                    color = c
                                )
                            }
                        }
                    }
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("unified_analyze_close_btn")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close analysis sheet",
                        tint = marketColors.subtleText,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            // 7 compact scrollable tabs (lazy — only selected tab renders)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                AnalyzeSheetTab.entries.forEach { tab ->
                    val selected = tab == activeTab
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        border = BorderStroke(
                            0.75.dp,
                            if (selected) MaterialTheme.colorScheme.primary else marketColors.cardBorder
                        ),
                        onClick = { activeTab = tab },
                        modifier = Modifier.testTag("analyze_tab_${tab.name.lowercase(Locale.US)}")
                    ) {
                        Text(
                            text = tab.label,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                            ),
                            color = if (selected) MaterialTheme.colorScheme.primary else marketColors.subtleText,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                }
            }

            when (activeTab) {
                AnalyzeSheetTab.OVERVIEW -> {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        border = BorderStroke(0.75.dp, marketColors.cardBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Unified Growth Factor",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = row.totalScore?.let { "Total $it/100" } ?: "FS 25•TS 25•RS 20•MS 15•SS 15",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp, fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                ScoreChipCell("FS", row.fsScore, Modifier.weight(1f))
                                ScoreChipCell("TS", row.tsScore, Modifier.weight(1f))
                                ScoreChipCell("RS", row.rsScore, Modifier.weight(1f))
                                ScoreChipCell("MS", row.msScore, Modifier.weight(1f))
                                ScoreChipCell("SS", row.ssScore, Modifier.weight(1f))
                                ScoreChipCell("MAS", row.masScore, Modifier.weight(1f))
                            }
                            Text(
                                text = "Weights: FS 25%, TS 25%, RS 20%, MS 15%, SS 15% • MAS & F% are context-only (no double-counting).",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp),
                                color = marketColors.subtleText
                            )

                            HorizontalDivider(thickness = 0.5.dp, color = marketColors.cardBorder.copy(alpha = 0.5f))

                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                ValuationMetricPill(
                                    label = "P/E vs Ind",
                                    value = if (row.peRatio != null) {
                                        val ind = row.industryPe?.let { String.format(Locale.US, " / %.1fx", it) } ?: " / N/A"
                                        String.format(Locale.US, "%.1fx%s", row.peRatio, ind)
                                    } else "N/A"
                                )
                                ValuationMetricPill(
                                    label = "ROCE",
                                    value = row.rocePct?.let { String.format(Locale.US, "%.1f%%", it) } ?: "N/A"
                                )
                                ValuationMetricPill(
                                    label = "vs Sector",
                                    value = row.vsSectorPct?.let { String.format(Locale.US, "%+.1f%%", it) } ?: "N/A",
                                    valueColor = when {
                                        row.vsSectorPct == null -> marketColors.subtleText
                                        row.vsSectorPct >= 0.0 -> marketColors.gain
                                        else -> marketColors.loss
                                    }
                                )
                                ValuationMetricPill(
                                    label = "vs Nifty",
                                    value = row.vsNiftyPct?.let { String.format(Locale.US, "%+.1f%%", it) } ?: "N/A",
                                    valueColor = when {
                                        row.vsNiftyPct == null -> marketColors.subtleText
                                        row.vsNiftyPct >= 0.0 -> marketColors.gain
                                        else -> marketColors.loss
                                    }
                                )
                                ValuationMetricPill(
                                    label = "Beta (Risk)",
                                    value = row.stockBeta?.let { String.format(Locale.US, "%.2f", it) } ?: "N/A"
                                )
                            }
                        }
                    }

                    // Local SWOT Snapshot
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Local SWOT Snapshot",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            LocalSwotQuadrant("Strengths", row.localSwot.strengths, marketColors.gain, Modifier.weight(1f))
                            LocalSwotQuadrant("Weaknesses", row.localSwot.weaknesses, marketColors.loss, Modifier.weight(1f))
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            LocalSwotQuadrant("Opportunities", row.localSwot.opportunities, MaterialTheme.colorScheme.primary, Modifier.weight(1f))
                            LocalSwotQuadrant("Threats", row.localSwot.threats, marketColors.signalAmber, Modifier.weight(1f))
                        }
                    }

                    // Quick AI Take
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                        border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Quick AI Take", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                                    val tsText = remember(activeQuickTake?.generatedAtMillis) {
                                        activeQuickTake?.generatedAtMillis?.let { formatAnalysisTimestamp(it) }.orEmpty()
                                    }
                                    Text(
                                        text = if (tsText.isNotBlank()) "Cached • $tsText" else "On-tap only • 4–5 concise bullets",
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                                        color = marketColors.subtleText
                                    )
                                }
                                Button(
                                    onClick = onRunQuickAi,
                                    enabled = !isAiLoading,
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("unified_sheet_quick_ai_btn")
                                ) {
                                    if (isAiLoading) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(14.dp),
                                            strokeWidth = 2.dp,
                                            color = MaterialTheme.colorScheme.onPrimary
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Rounded.AutoAwesome,
                                            contentDescription = "Run Quick AI for ${row.ticker}",
                                            modifier = Modifier.size(15.dp)
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = when {
                                            isAiLoading -> "Thinking..."
                                            activeQuickTake != null -> "Refresh AI"
                                            else -> "Quick AI"
                                        },
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1
                                    )
                                }
                            }
                            if (quickAiState is QuickAiUiState.Error) {
                                Text(quickAiState.message, style = MaterialTheme.typography.labelSmall, color = marketColors.loss)
                            }
                            if (activeQuickTake != null) {
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                                ) {
                                    Text(
                                        text = "Verdict: ${activeQuickTake.verdict}",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    activeQuickTake.bullets.forEach { bullet ->
                                        Text(
                                            text = "• $bullet",
                                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp, lineHeight = 16.sp),
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                AnalyzeSheetTab.TECHNICAL -> {
                    AnalyzeTechnicalTabContent(
                        row = row,
                        hubScores = atomicSnapshot.hubScores,
                        globalVgTimeframe = globalVgTf,
                        onSelectGlobalTimeframe = { tf ->
                            com.example.data.repository.UnifiedVolumeGainerEngine.setGlobalTimeframe(tf, store)
                        }
                    )
                }

                AnalyzeSheetTab.VG_MTF -> {
                    val uvgSnap = com.example.data.repository.UnifiedVolumeGainerEngine.resolve(
                        atomicSnapshot.unifiedVgResults,
                        row.symbol
                    )
                    VgMtfDetailCard(
                        symbol = row.symbol,
                        ticker = row.ticker,
                        snapshot = uvgSnap,
                        activeTimeframeLabel = globalVgTf.key,
                        initiallyExpanded = true
                    )
                }

                AnalyzeSheetTab.RELATIVE -> {
                    AnalyzeRelativeAndSectorTabContent(
                        row = row,
                        relRow = relativeRow,
                        sectorIntel = row.sectorIntelligence
                    )
                }

                AnalyzeSheetTab.VALUATION -> {
                    AnalyzeValuationTabContent(
                        row = row,
                        valIntel = row.valuationIntelligence
                    )
                }

                AnalyzeSheetTab.PEERS -> {
                    AnalyzePeersTabContent(
                        peerIntel = row.peerIntelligence,
                        onOpenPeerDetail = { peerSym ->
                            onDismiss()
                            onOpenChart(peerSym)
                        }
                    )
                }

                AnalyzeSheetTab.RISK -> {
                    AnalyzeRiskTabContent(risk = row.stockRiskMetrics)
                }
            }

            OutlinedButton(
                onClick = {
                    onDismiss()
                    onOpenChart(row.symbol)
                },
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("unified_sheet_open_chart_btn")
            ) {
                Icon(
                    imageVector = Icons.Rounded.ShowChart,
                    contentDescription = "Open full chart for ${row.ticker}",
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Open Full Chart & Details")
            }

            Spacer(modifier = Modifier.height(6.dp))
        }
    }
}

@Composable
private fun ScoreChipCell(
    label: String,
    score: Int?,
    modifier: Modifier = Modifier
) {
    val marketColors = LocalMarketColors.current
    val fg = when {
        score == null -> marketColors.subtleText
        score >= 70 -> marketColors.strongGain
        score >= 50 -> marketColors.gain
        score >= 35 -> marketColors.signalAmber
        else -> marketColors.loss
    }
    val bg = when {
        score == null -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
        score >= 70 -> marketColors.strongGainContainer.copy(alpha = 0.7f)
        score >= 50 -> marketColors.gainContainer.copy(alpha = 0.7f)
        score >= 35 -> marketColors.signalAmberContainer.copy(alpha = 0.7f)
        else -> marketColors.lossContainer.copy(alpha = 0.7f)
    }
    Surface(
        shape = RoundedCornerShape(7.dp),
        color = bg,
        modifier = modifier
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(vertical = 5.dp, horizontal = 4.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                color = marketColors.subtleText
            )
            Text(
                text = score?.toString() ?: "N/A",
                style = TabularPriceStyle.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Bold),
                color = fg
            )
        }
    }
}

@Composable
private fun ValuationMetricPill(
    label: String,
    value: String,
    valueColor: Color = MaterialTheme.colorScheme.onSurface
) {
    val marketColors = LocalMarketColors.current
    Surface(
        shape = RoundedCornerShape(7.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(0.6.dp, marketColors.cardBorder)
    ) {
        Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp),
                color = marketColors.subtleText,
                maxLines = 1
            )
            Text(
                text = value,
                style = TabularPriceStyle.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Bold),
                color = valueColor,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun LocalSwotQuadrant(
    title: String,
    bullets: List<String>,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = accent.copy(alpha = 0.08f),
        border = BorderStroke(0.6.dp, accent.copy(alpha = 0.3f)),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                fontWeight = FontWeight.Bold,
                color = accent
            )
            bullets.forEach { b ->
                Text(
                    text = "• $b",
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 10.sp, lineHeight = 13.sp),
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.9f)
                )
            }
        }
    }
}
