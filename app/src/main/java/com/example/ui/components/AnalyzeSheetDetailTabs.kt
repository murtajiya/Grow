package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.repository.TechnicalScoreHub
import com.example.data.repository.TechnicalScoreResult
import com.example.data.repository.VgTimeframe
import com.example.domain.indicator.FiveBandSignal
import com.example.domain.indicator.FreshnessStatusBadge
import com.example.domain.indicator.HolisticValuationVerdict
import com.example.domain.indicator.PeerExtendedMetrics
import com.example.domain.indicator.PeerIntelligenceSummary
import com.example.domain.indicator.RelativePerformanceRow
import com.example.domain.indicator.RiskTier
import com.example.domain.indicator.SectorIntelligence
import com.example.domain.indicator.StockRiskMetrics
import com.example.domain.indicator.StockValuationRow
import com.example.domain.indicator.ValuationIntelligence
import com.example.ui.theme.LocalMarketColors
import com.example.ui.theme.MarketColors
import com.example.ui.theme.TabularPriceStyle
import java.util.Locale

@Composable
internal fun FreshnessBadgePill(badge: FreshnessStatusBadge) {
    val marketColors = LocalMarketColors.current
    val (fg, bg) = when (badge) {
        FreshnessStatusBadge.LIVE -> marketColors.strongGain to marketColors.strongGainContainer
        FreshnessStatusBadge.DELAYED -> marketColors.signalAmber to marketColors.signalAmberContainer
        FreshnessStatusBadge.CACHED -> MaterialTheme.colorScheme.primary to MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)
        FreshnessStatusBadge.STALE -> marketColors.loss to marketColors.lossContainer
        FreshnessStatusBadge.UNAVAILABLE -> marketColors.subtleText to MaterialTheme.colorScheme.surfaceVariant
    }
    Surface(shape = RoundedCornerShape(4.dp), color = bg) {
        Text(
            text = badge.label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp, fontWeight = FontWeight.Bold),
            color = fg,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.5.dp)
        )
    }
}

private fun fiveBandColors(band: FiveBandSignal, marketColors: MarketColors): Pair<Color, Color> = when (band) {
    FiveBandSignal.STRONG_BULLISH -> marketColors.strongGain to marketColors.strongGainContainer
    FiveBandSignal.BULLISH -> marketColors.gain to marketColors.gainContainer
    FiveBandSignal.NEUTRAL -> marketColors.signalAmber to marketColors.signalAmberContainer
    FiveBandSignal.BEARISH -> marketColors.loss to marketColors.lossContainer.copy(alpha = 0.7f)
    FiveBandSignal.STRONG_BEARISH -> marketColors.loss to marketColors.lossContainer
}

private fun riskTierColors(tier: RiskTier, marketColors: MarketColors): Pair<Color, Color> = when (tier) {
    RiskTier.VERY_LOW -> marketColors.strongGain to marketColors.strongGainContainer
    RiskTier.LOW -> marketColors.gain to marketColors.gainContainer
    RiskTier.MODERATE -> marketColors.signalAmber to marketColors.signalAmberContainer
    RiskTier.HIGH -> marketColors.loss to marketColors.lossContainer.copy(alpha = 0.75f)
    RiskTier.VERY_HIGH -> marketColors.loss to marketColors.lossContainer
    RiskTier.UNAVAILABLE -> marketColors.subtleText to marketColors.subtleText.copy(alpha = 0.14f)
}

@Composable
internal fun AnalyzeTechnicalTabContent(
    row: StockValuationRow,
    hubScores: Map<String, TechnicalScoreResult>,
    globalVgTimeframe: VgTimeframe,
    onSelectGlobalTimeframe: (VgTimeframe) -> Unit
) {
    val marketColors = LocalMarketColors.current
    val tfLabel = TechnicalScoreHub.normalizeTimeframe(globalVgTimeframe.key)
    val tsResult = remember(hubScores, row.symbol, tfLabel) {
        TechnicalScoreHub.resolve(hubScores, row.symbol, tfLabel)
            ?: TechnicalScoreHub.resolve(hubScores, row.symbol, "1D")
            ?: TechnicalScoreHub.resolve(hubScores, row.symbol, "15m")
    }
    val summary = tsResult?.summary
    val effectiveScore = tsResult?.score ?: row.tsScore
    val maBand = summary?.let { FiveBandSignal.fromRecommendation(it.maRec, it.maBuy + it.maNeutral + it.maSell) }
    val oscBand = summary?.let { FiveBandSignal.fromRecommendation(it.oscillatorRec, it.oscillatorBuy + it.oscillatorNeutral + it.oscillatorSell) }
    val overallBand = summary?.let { FiveBandSignal.fromRecommendation(it.overallRec, it.totalBuy + it.totalNeutral + it.totalSell) }
        ?: FiveBandSignal.fromRecommendation((effectiveScore - 50) / 50.0, 1)

    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        // Shared global timeframe pills
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            VgTimeframe.entries.forEach { tf ->
                val active = tf == globalVgTimeframe
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    border = BorderStroke(
                        0.7.dp,
                        if (active) MaterialTheme.colorScheme.primary else marketColors.cardBorder
                    ),
                    onClick = { onSelectGlobalTimeframe(tf) },
                    modifier = Modifier.testTag("analyze_tech_tf_${tf.key.lowercase(Locale.US)}")
                ) {
                    Text(
                        text = tf.shortLabel,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 10.sp,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
                        ),
                        color = if (active) MaterialTheme.colorScheme.primary else marketColors.subtleText,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                    )
                }
            }
        }

        val (ovFg, ovBg) = fiveBandColors(overallBand, marketColors)
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
            border = BorderStroke(0.75.dp, marketColors.cardBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Unified Technical Score (${summary?.timeframeLabel ?: tfLabel})",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = if (summary != null) "${summary.candleCount} cached bars • TechnicalScoreHub" else "Cached score snapshot",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                        color = marketColors.subtleText
                    )
                }
                Surface(shape = RoundedCornerShape(7.dp), color = ovBg) {
                    Text(
                        text = "$effectiveScore/100 • ${overallBand.label}",
                        style = TabularPriceStyle.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Bold),
                        color = ovFg,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }
        }

        // Separate Moving Average Summary & Oscillator Summary cards
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SignalBreakdownBox(
                title = "Moving Averages",
                band = maBand,
                buy = summary?.maBuy,
                neutral = summary?.maNeutral,
                sell = summary?.maSell,
                missingReason = "No cached bars for $tfLabel",
                modifier = Modifier.weight(1f)
            )
            SignalBreakdownBox(
                title = "Oscillators",
                band = oscBand,
                buy = summary?.oscillatorBuy,
                neutral = summary?.oscillatorNeutral,
                sell = summary?.oscillatorSell,
                missingReason = "No cached bars for $tfLabel",
                modifier = Modifier.weight(1f)
            )
        }

        // Beta clearly identified as a risk metric (not a trend signal)
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(0.6.dp, marketColors.cardBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Beta (Risk / Volatility Metric)",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = row.stockRiskMetrics?.betaSourceNote ?: "Sensitivity vs Nifty 50 (1.0 = market)",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                        color = marketColors.subtleText
                    )
                }
                Text(
                    text = row.stockBeta?.let { String.format(Locale.US, "%.2f", it) } ?: "N/A",
                    style = TabularPriceStyle.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

@Composable
private fun SignalBreakdownBox(
    title: String,
    band: FiveBandSignal?,
    buy: Int?,
    neutral: Int?,
    sell: Int?,
    missingReason: String,
    modifier: Modifier = Modifier
) {
    val marketColors = LocalMarketColors.current
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(0.75.dp, marketColors.cardBorder),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(9.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface
            )
            if (band != null && buy != null && neutral != null && sell != null) {
                val (fg, bg) = fiveBandColors(band, marketColors)
                Surface(shape = RoundedCornerShape(5.dp), color = bg) {
                    Text(
                        text = band.label,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp, fontWeight = FontWeight.Bold),
                        color = fg,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    CountChip("Buy", buy, marketColors.gain)
                    CountChip("Neut", neutral, marketColors.signalAmber)
                    CountChip("Sell", sell, marketColors.loss)
                }
            } else {
                Text(
                    text = "N/A",
                    style = TabularPriceStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold),
                    color = marketColors.subtleText
                )
                Text(
                    text = missingReason,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp),
                    color = marketColors.subtleText
                )
            }
        }
    }
}

@Composable
private fun CountChip(label: String, count: Int, color: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = "$count",
            style = TabularPriceStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold),
            color = color
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp),
            color = LocalMarketColors.current.subtleText
        )
    }
}

@Composable
internal fun AnalyzeRelativeAndSectorTabContent(
    row: StockValuationRow,
    relRow: RelativePerformanceRow?,
    sectorIntel: SectorIntelligence?
) {
    val marketColors = LocalMarketColors.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        // Sector & Industry Classification card
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
            border = BorderStroke(0.7.dp, marketColors.cardBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Sector & Industry Intelligence",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold
                    )
                    if (sectorIntel != null) {
                        val cueColor = when (sectorIntel.sectorRotationCue) {
                            "Leading", "Improving" -> marketColors.gain
                            "Weakening", "Lagging" -> marketColors.loss
                            else -> marketColors.subtleText
                        }
                        Surface(
                            shape = RoundedCornerShape(5.dp),
                            color = cueColor.copy(alpha = 0.14f)
                        ) {
                            Text(
                                text = "Rotation: ${sectorIntel.sectorRotationCue}",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                                color = cueColor,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
                Text(
                    text = "Exact Industry: ${sectorIntel?.exactIndustryLabel ?: row.sector}  •  Broad Bucket: ${sectorIntel?.broadSectorBucket ?: "—"}",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                    color = MaterialTheme.colorScheme.onSurface
                )
                val benchText = sectorIntel?.let {
                    if (it.isBroadFallback) "Sector Benchmark: ${it.resolvedBenchmarkLabel} (broad fallback)"
                    else "Sector Benchmark: ${it.resolvedBenchmarkLabel}"
                } ?: "Sector Benchmark: ${row.mappedSectorIndexName ?: "N/A — unmapped"}"
                Text(
                    text = benchText,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                    color = marketColors.subtleText
                )
                if (sectorIntel?.bullishStockWeakSectorFlag == true && sectorIntel.flagNote != null) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = marketColors.signalAmberContainer,
                        border = BorderStroke(0.6.dp, marketColors.signalAmber.copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.WarningAmber,
                                contentDescription = "Divergence alert",
                                tint = marketColors.signalAmber,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = sectorIntel.flagNote,
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.SemiBold),
                                color = marketColors.signalAmber
                            )
                        }
                    }
                }
            }
        }

        // Excess return table (1D/1W/1M/3M/6M/1Y) vs Nifty, Sector Index, Peer Median
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(0.75.dp, marketColors.cardBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .padding(9.dp)
                    .horizontalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "Excess Return vs Benchmarks (Separate from RS Score ${row.rsScore?.let { "$it/100" } ?: "N/A"})",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
                )
                val cols = listOf("1D", "1W", "1M", "3M", "6M", "1Y")
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Benchmark", style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp), color = marketColors.subtleText, modifier = Modifier.width(90.dp))
                    cols.forEach { h ->
                        Text(h, style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold), color = marketColors.subtleText, textAlign = TextAlign.End, modifier = Modifier.width(48.dp))
                    }
                }
                HorizontalDivider(thickness = 0.5.dp, color = marketColors.cardBorder.copy(alpha = 0.6f))
                RelativeLine("vs Nifty 50", relRow?.vsNifty?.let { listOf(it.d1, it.w1, it.m1, it.m3, it.m6, it.y1) })
                RelativeLine("vs ${relRow?.sectorBenchmarkLabel ?: "Sector"}", relRow?.vsSector?.let { listOf(it.d1, it.w1, it.m1, it.m3, it.m6, it.y1) })
                RelativeLine("vs Local Peers", relRow?.vsIndustry?.let { listOf(it.d1, it.w1, it.m1, it.m3, it.m6, it.y1) })
                if (relRow == null) {
                    Text(
                        text = "N/A — benchmark history not cached yet",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                        color = marketColors.subtleText
                    )
                }
            }
        }
    }
}

@Composable
private fun RelativeLine(label: String, values: List<Double?>?) {
    val marketColors = LocalMarketColors.current
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp, fontWeight = FontWeight.Medium),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.width(90.dp)
        )
        (values ?: List(6) { null }).forEach { v ->
            val txt = v?.let { String.format(Locale.US, "%+.1f%%", it) } ?: "N/A"
            val col = when {
                v == null -> marketColors.subtleText
                v >= 0.0 -> marketColors.gain
                else -> marketColors.loss
            }
            Text(
                text = txt,
                style = TabularPriceStyle.copy(fontSize = 9.sp, fontWeight = FontWeight.SemiBold),
                color = col,
                textAlign = TextAlign.End,
                modifier = Modifier.width(48.dp)
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AnalyzeValuationTabContent(
    row: StockValuationRow,
    valIntel: ValuationIntelligence?
) {
    val marketColors = LocalMarketColors.current
    val verdict = valIntel?.verdict ?: HolisticValuationVerdict.UNAVAILABLE
    val (vFg, vBg) = when (verdict) {
        HolisticValuationVerdict.UNDERVALUED -> marketColors.strongGain to marketColors.strongGainContainer
        HolisticValuationVerdict.FAIRLY_VALUED -> marketColors.gain to marketColors.gainContainer
        HolisticValuationVerdict.MODERATELY_OVERVALUED -> marketColors.signalAmber to marketColors.signalAmberContainer
        HolisticValuationVerdict.HIGHLY_OVERVALUED -> marketColors.loss to marketColors.lossContainer
        HolisticValuationVerdict.UNAVAILABLE -> marketColors.subtleText to MaterialTheme.colorScheme.surfaceVariant
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = vBg.copy(alpha = 0.65f),
            border = BorderStroke(0.75.dp, vFg.copy(alpha = 0.4f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Holistic Verdict: ${verdict.label}",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = vFg
                )
                Text(
                    text = valIntel?.verdictReason ?: "Cached valuation multiples unavailable",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            KeyReasonTile("P/E", valIntel?.peRatio?.let { String.format(Locale.US, "%.1fx", it) } ?: row.peRatio?.let { String.format(Locale.US, "%.1fx", it) }, "No P/E in cache")
            KeyReasonTile("Ind P/E", valIntel?.industryPe?.let { String.format(Locale.US, "%.1fx", it) } ?: row.industryPe?.let { String.format(Locale.US, "%.1fx", it) }, "Need ≥2 peers")
            KeyReasonTile("P/E Gap", valIntel?.peGapPct?.let { String.format(Locale.US, "%+.0f%%", it) } ?: row.peGapPct?.let { String.format(Locale.US, "%+.0f%%", it) }, "Needs P/E & Ind P/E")
            KeyReasonTile("PEG", valIntel?.peg?.let { String.format(Locale.US, "%.2f", it) } ?: row.peg?.let { String.format(Locale.US, "%.2f", it) }, "Needs growth > 1%")
            KeyReasonTile("P/B", valIntel?.pbRatio?.let { String.format(Locale.US, "%.2fx", it) }, "No deep cache")
            KeyReasonTile("EV/EBITDA", valIntel?.evToEbitda?.let { String.format(Locale.US, "%.1fx", it) }, "No deep cache")
            KeyReasonTile("Div Yield", valIntel?.dividendYieldPct?.let { String.format(Locale.US, "%.2f%%", it) }, "Not cached")
            KeyReasonTile("ROE", valIntel?.roePct?.let { String.format(Locale.US, "%.1f%%", it) }, "Not cached")
            KeyReasonTile("ROCE", valIntel?.rocePct?.let { String.format(Locale.US, "%.1f%%", it) } ?: row.rocePct?.let { String.format(Locale.US, "%.1f%%", it) }, "Not cached")
            KeyReasonTile("D/E", valIntel?.debtToEquity?.let { String.format(Locale.US, "%.2f", it) }, "Not cached")
            KeyReasonTile("OPM", valIntel?.operatingMarginPct?.let { String.format(Locale.US, "%.1f%%", it) }, "Not cached")
            KeyReasonTile("NPM", valIntel?.netMarginPct?.let { String.format(Locale.US, "%.1f%%", it) }, "Not cached")
            KeyReasonTile("Rev Grw", valIntel?.revenueGrowthPct?.let { String.format(Locale.US, "%+.1f%%", it) }, "Not cached")
            KeyReasonTile("Profit Grw", valIntel?.profitGrowthPct?.let { String.format(Locale.US, "%+.1f%%", it) }, "Not cached")
            KeyReasonTile("EPS Grw", valIntel?.epsGrowthPct?.let { String.format(Locale.US, "%+.1f%%", it) }, "Not cached")
            KeyReasonTile("P/S", valIntel?.priceToSales?.let { String.format(Locale.US, "%.2fx", it) }, valIntel?.priceToSalesReason ?: "Unavailable in free feed")
            KeyReasonTile("Fwd P/E", valIntel?.forwardPe?.let { String.format(Locale.US, "%.1fx", it) }, valIntel?.forwardPeReason ?: "No forward consensus")
            KeyReasonTile("Hist P/E", valIntel?.historicalPeRange, valIntel?.historicalPeRangeReason ?: "No historical P/E feed")
        }
        Text(
            text = "Source / Period: ${valIntel?.sourceAndPeriod ?: "Cached TTM Feed"}",
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp),
            color = marketColors.subtleText
        )
    }
}

@Composable
private fun KeyReasonTile(label: String, value: String?, missingReason: String) {
    val marketColors = LocalMarketColors.current
    Surface(
        shape = RoundedCornerShape(7.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(0.6.dp, marketColors.cardBorder),
        modifier = Modifier.width(102.dp)
    ) {
        Column(modifier = Modifier.padding(horizontal = 7.dp, vertical = 5.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp), color = marketColors.subtleText, maxLines = 1)
            Text(
                text = value ?: "N/A",
                style = TabularPriceStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold),
                color = if (value != null) MaterialTheme.colorScheme.onSurface else marketColors.subtleText,
                maxLines = 1
            )
            if (value == null) {
                Text(
                    text = missingReason,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 7.5.sp, lineHeight = 9.sp),
                    color = marketColors.subtleText.copy(alpha = 0.8f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AnalyzePeersTabContent(
    peerIntel: PeerIntelligenceSummary?,
    onOpenPeerDetail: (String) -> Unit
) {
    val marketColors = LocalMarketColors.current
    var sortKey by remember { mutableStateOf("TOT") }
    if (peerIntel == null || peerIntel.rows.isEmpty()) {
        Text(
            text = "N/A — ${peerIntel?.note ?: "No cached sector peers available in local universe"}",
            style = MaterialTheme.typography.labelSmall,
            color = marketColors.subtleText
        )
        return
    }
    val sortedRows = remember(peerIntel.rows, sortKey) {
        when (sortKey) {
            "TS" -> peerIntel.rows.sortedByDescending { it.tsScore ?: Int.MIN_VALUE }
            "FS" -> peerIntel.rows.sortedByDescending { it.fsScore ?: Int.MIN_VALUE }
            "ROCE" -> peerIntel.rows.sortedByDescending { it.rocePct ?: Double.NEGATIVE_INFINITY }
            "PE" -> peerIntel.rows.sortedBy { it.peRatio ?: Double.POSITIVE_INFINITY }
            else -> peerIntel.rows.sortedByDescending { it.totalScore ?: Int.MIN_VALUE }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        Text(
            text = peerIntel.note,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
            color = marketColors.subtleText
        )
        // 6 Category Ranks
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            peerIntel.ranks.forEach { rk ->
                Surface(
                    shape = RoundedCornerShape(7.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    border = BorderStroke(0.6.dp, marketColors.cardBorder)
                ) {
                    Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
                        Text(rk.category, style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp), color = marketColors.subtleText)
                        Text(
                            text = if (rk.rank != null) "#${rk.rank} / ${rk.total}" else "N/A",
                            style = TabularPriceStyle.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Bold),
                            color = if (rk.rank == 1) marketColors.strongGain else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }
        // Sortable Peer Comparison Table + Peer Median row
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(0.75.dp, marketColors.cardBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .padding(8.dp)
                    .horizontalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Peer", style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold), modifier = Modifier.width(68.dp))
                    listOf("TOT" to "TOT", "TS" to "TS", "FS" to "FS", "ROCE" to "ROCE", "PE" to "P/E").forEach { (k, lbl) ->
                        Text(
                            text = if (sortKey == k) "$lbl▾" else lbl,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                            color = if (sortKey == k) MaterialTheme.colorScheme.primary else marketColors.subtleText,
                            textAlign = TextAlign.End,
                            modifier = Modifier
                                .width(46.dp)
                                .clickable { sortKey = k }
                        )
                    }
                    listOf("RS", "MS", "SS", "ROE", "PEG", "P/B", "EV/E", "D/E", "OPM", "NPM", "Rev%", "Pat%", "Eps%").forEach { lbl ->
                        Text(lbl, style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp), color = marketColors.subtleText, textAlign = TextAlign.End, modifier = Modifier.width(46.dp))
                    }
                }
                HorizontalDivider(thickness = 0.5.dp, color = marketColors.cardBorder)
                sortedRows.forEach { p ->
                    PeerTableLine(p, isMedian = false, onClick = { if (!p.isCurrentStock) onOpenPeerDetail(p.symbol) })
                }
                peerIntel.peerMedian?.let { med ->
                    HorizontalDivider(thickness = 0.8.dp, color = MaterialTheme.colorScheme.primary.copy(alpha = 0.4f))
                    PeerTableLine(med, isMedian = true, onClick = {})
                }
            }
        }
    }
}

@Composable
private fun PeerTableLine(p: PeerExtendedMetrics, isMedian: Boolean, onClick: () -> Unit) {
    val marketColors = LocalMarketColors.current
    val fg = when {
        isMedian -> MaterialTheme.colorScheme.primary
        p.isCurrentStock -> MaterialTheme.colorScheme.onSurface
        else -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.9f)
    }
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clickable(enabled = !isMedian && !p.isCurrentStock, onClick = onClick)
            .padding(vertical = 2.dp)
    ) {
        Text(
            text = if (p.isCurrentStock) "${p.ticker}*" else p.ticker,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 9.5.sp,
                fontWeight = if (isMedian || p.isCurrentStock) FontWeight.Bold else FontWeight.Medium
            ),
            color = fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.width(68.dp)
        )
        @Composable
        fun cell(text: String) = Text(
            text = text,
            style = TabularPriceStyle.copy(fontSize = 9.sp, fontWeight = if (isMedian) FontWeight.Bold else FontWeight.Normal),
            color = if (text == "N/A") marketColors.subtleText else fg,
            textAlign = TextAlign.End,
            modifier = Modifier.width(46.dp)
        )
        cell(p.totalScore?.toString() ?: "N/A")
        cell(p.tsScore?.toString() ?: "N/A")
        cell(p.fsScore?.toString() ?: "N/A")
        cell(p.rocePct?.let { String.format(Locale.US, "%.1f%%", it) } ?: "N/A")
        cell(p.peRatio?.let { String.format(Locale.US, "%.1fx", it) } ?: "N/A")
        cell(p.rsScore?.toString() ?: "N/A")
        cell(p.msScore?.toString() ?: "N/A")
        cell(p.ssScore?.toString() ?: "N/A")
        cell(p.roePct?.let { String.format(Locale.US, "%.1f%%", it) } ?: "N/A")
        cell(p.pegRatio?.let { String.format(Locale.US, "%.2f", it) } ?: "N/A")
        cell(p.pbRatio?.let { String.format(Locale.US, "%.1fx", it) } ?: "N/A")
        cell(p.evToEbitda?.let { String.format(Locale.US, "%.1fx", it) } ?: "N/A")
        cell(p.debtToEquity?.let { String.format(Locale.US, "%.2f", it) } ?: "N/A")
        cell(p.opMarginPct?.let { String.format(Locale.US, "%.1f%%", it) } ?: "N/A")
        cell(p.netMarginPct?.let { String.format(Locale.US, "%.1f%%", it) } ?: "N/A")
        cell(p.revGrowthPct?.let { String.format(Locale.US, "%+.0f%%", it) } ?: "N/A")
        cell(p.profitGrowthPct?.let { String.format(Locale.US, "%+.0f%%", it) } ?: "N/A")
        cell(p.epsGrowthPct?.let { String.format(Locale.US, "%+.0f%%", it) } ?: "N/A")
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AnalyzeRiskTabContent(risk: StockRiskMetrics?) {
    val marketColors = LocalMarketColors.current
    if (risk == null) {
        Text(
            text = "N/A — Risk analytics unavailable until daily history loads.",
            style = MaterialTheme.typography.labelSmall,
            color = marketColors.subtleText
        )
        return
    }
    val (tierFg, tierBg) = riskTierColors(risk.riskTier, marketColors)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = tierBg.copy(alpha = 0.6f),
            border = BorderStroke(0.75.dp, tierFg.copy(alpha = 0.35f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Risk Tier: ${risk.riskTier.label}", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = tierFg)
                    Text(
                        text = "${risk.lookbackLabel} • ${risk.dataPointsCount} sessions • Rf ${String.format(Locale.US, "%.1f%%", risk.riskFreeRatePct)}",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                Text(
                    text = risk.annualizedVolatilityPct?.let { String.format(Locale.US, "%.1f%% vol", it) } ?: "N/A",
                    style = TabularPriceStyle.copy(fontSize = 11.5.sp, fontWeight = FontWeight.Bold),
                    color = tierFg
                )
            }
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            val miss = risk.missingReason ?: "Need ≥30 daily bars"
            KeyReasonTile("Beta (vs N50)", risk.beta?.let { String.format(Locale.US, "%.2f", it) }, miss)
            KeyReasonTile("Alpha (Ann)", risk.alphaAnnualizedPct?.let { String.format(Locale.US, "%+.1f%%", it) }, miss)
            KeyReasonTile("Ann Volatility", risk.annualizedVolatilityPct?.let { String.format(Locale.US, "%.1f%%", it) }, miss)
            KeyReasonTile("Daily Std Dev", risk.dailyStdDevPct?.let { String.format(Locale.US, "%.2f%%", it) }, miss)
            KeyReasonTile("Downside Dev", risk.downsideDeviationPct?.let { String.format(Locale.US, "%.1f%%", it) }, miss)
            KeyReasonTile("Max Drawdown", risk.maxDrawdownPct?.let { String.format(Locale.US, "−%.1f%%", it) }, miss)
            KeyReasonTile("Sharpe Ratio", risk.sharpeRatio?.let { String.format(Locale.US, "%.2f", it) }, miss)
            KeyReasonTile("Sortino Ratio", risk.sortinoRatio?.let { String.format(Locale.US, "%.2f", it) }, miss)
            KeyReasonTile("Bench Corr", risk.benchmarkCorrelation?.let { String.format(Locale.US, "%.2f", it) }, miss)
            KeyReasonTile("VaR (95% 1D)", risk.var95DailyPct?.let { String.format(Locale.US, "−%.2f%%", it) }, miss)
        }
        // ATR explicitly separated from annualized volatility
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(0.6.dp, marketColors.cardBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "ATR(14) — Daily Range (Separate from Volatility)",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
                    )
                    Text(
                        text = "Average true intraday/daily price swing, not annualized σ.",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp),
                        color = marketColors.subtleText
                    )
                }
                Text(
                    text = if (risk.atr14 != null) {
                        val pctPart = risk.atr14Pct?.let { String.format(Locale.US, " (%.1f%%)", it) }.orEmpty()
                        String.format(Locale.US, "₹%.2f%s", risk.atr14, pctPart)
                    } else "N/A",
                    style = TabularPriceStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold)
                )
            }
        }
        Text(
            text = "Assumptions: ${risk.varAssumptions} • Annualized using 252 trading days • Risk-free rate ${String.format(Locale.US, "%.1f%%", risk.riskFreeRatePct)}.",
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp, lineHeight = 11.sp),
            color = marketColors.subtleText
        )
    }
}
