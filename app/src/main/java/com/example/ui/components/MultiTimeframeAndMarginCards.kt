package com.example.ui.components

import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.repository.TechnicalScoreHub
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.indicator.IndicatorSignal
import com.example.domain.indicator.MultiTimeframeTechnicalCalculator
import com.example.domain.indicator.SupportResistanceOverlay
import com.example.domain.indicator.TimeframeTechnicalSummary
import com.example.domain.model.IntradayStock
import com.example.domain.model.MarginScoreRating
import com.example.domain.model.MarginScoreSummary
import com.example.domain.model.ScoreRating
import com.example.domain.model.TechnicalChartAnalysis
import com.example.domain.model.TechnicalIndicatorBreakdown
import com.example.domain.model.TechnicalSummary
import com.example.ui.theme.LocalMarketColors
import com.example.ui.theme.TabularPriceStyle
import java.util.Locale
import kotlin.math.roundToLong

/**
 * Multi-Timeframe Technical Score (TS) Card displaying TradingView / Investing.com / Groww
 * consensus Technical Score (0–100) and rating across 5m, 15m, 30m, 1h, and 1D timeframes
 * computed on real live OHLCV candles. Always expanded by default.
 */
@Composable
fun MultiTimeframeTechnicalScoreCard(
    stock: IntradayStock?,
    technicals: TechnicalSummary,
    breakdown: TechnicalIndicatorBreakdown?,
    multiTimeframeTechnicals: Map<String, TimeframeTechnicalSummary>,
    isLoadingMultiTimeframe: Boolean,
    livePrice: Double,
    chartAnalysis: TechnicalChartAnalysis? = null,
    supportResistance: SupportResistanceOverlay? = null,
    syncedTimeframeLabel: String? = null,
    initiallyExpanded: Boolean = true,
    modifier: Modifier = Modifier
) {
    val marketColors = LocalMarketColors.current
    val symKey = stock?.metadata?.symbol ?: "ts"
    var expanded by rememberSaveable("mtf_ts_expanded_$symKey") {
        mutableStateOf(initiallyExpanded)
    }
    var selectedTf by rememberSaveable("mtf_ts_selected_tf_$symKey") {
        mutableStateOf(syncedTimeframeLabel?.takeIf { it in MultiTimeframeTechnicalCalculator.TIMEFRAME_ORDER } ?: "15m")
    }
    var showAllIndicators by rememberSaveable("mtf_ts_show_indicators_$symKey") {
        mutableStateOf(false)
    }

    LaunchedEffect(syncedTimeframeLabel) {
        if (!syncedTimeframeLabel.isNullOrBlank() && syncedTimeframeLabel in MultiTimeframeTechnicalCalculator.TIMEFRAME_ORDER) {
            selectedTf = syncedTimeframeLabel
        }
    }

    val hubScores by TechnicalScoreHub.scores.collectAsStateWithLifecycle()
    val effectiveSummaries = remember(hubScores, symKey, multiTimeframeTechnicals) {
        val fromHub = TechnicalScoreHub.getAllTimeframeSummaries(symKey, hubScores)
        if (fromHub.isEmpty()) {
            multiTimeframeTechnicals
        } else {
            LinkedHashMap<String, TimeframeTechnicalSummary>(8).apply {
                putAll(multiTimeframeTechnicals)
                putAll(fromHub)
            }
        }
    }
    val hubSelectedResult = TechnicalScoreHub.resolve(hubScores, symKey, selectedTf)
    val activeSummary = hubSelectedResult?.summary
        ?: effectiveSummaries[selectedTf]
        ?: effectiveSummaries.values.firstOrNull()

    val headerScore = hubSelectedResult?.score ?: activeSummary?.score ?: technicals.technicalScore
    val headerRating = hubSelectedResult?.scoreRating ?: activeSummary?.rating ?: technicals.technicalRating
    val (tsColor, tsBg) = mtfScoreColors(headerRating, marketColors)

    val displayS1 = supportResistance?.supports?.firstOrNull()?.price ?: chartAnalysis?.supportLevel
    val displayR1 = supportResistance?.resistances?.firstOrNull()?.price ?: chartAnalysis?.resistanceLevel
    fun fmtLevel(p: Double): String = if (p >= 1000.0) "₹${p.roundToLong()}" else String.format(Locale.US, "₹%.1f", p)

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, marketColors.cardBorder),
        modifier = modifier
            .fillMaxWidth()
            .testTag("multi_timeframe_ts_card")
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { expanded = !expanded }
                    .padding(vertical = 2.dp)
                    .testTag("mtf_ts_expand_toggle"),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Technical Score & Analysis",
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val srSnippet = buildString {
                        displayS1?.takeIf { it.isFinite() && it > 0.0 }?.let { append("S1 ${fmtLevel(it)}") }
                        displayR1?.takeIf { it.isFinite() && it > 0.0 }?.let {
                            if (isNotEmpty()) append("·")
                            append("R1 ${fmtLevel(it)}")
                        }
                    }
                    val subtitle = buildString {
                        if (activeSummary != null) {
                            append("${activeSummary.timeframeLabel}: B${activeSummary.totalBuy}·N${activeSummary.totalNeutral}·S${activeSummary.totalSell}")
                        } else if (isLoadingMultiTimeframe) {
                            append("Computing 1m–1W consensus…")
                        } else {
                            append("RSI ${String.format(Locale.US, "%.1f", technicals.rsi14)} • MACD ${if (technicals.isMacdBullish) "Bull" else "Bear"}")
                        }
                        if (srSnippet.isNotEmpty()) {
                            append(" • ")
                            append(srSnippet)
                        }
                    }
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 11.sp,
                            letterSpacing = (-0.2).sp
                        ),
                        color = marketColors.subtleText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(modifier = Modifier.width(6.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = tsBg,
                        modifier = Modifier.testTag("mtf_ts_header_badge")
                    ) {
                        Text(
                            text = "$headerScore • ${headerRating.label}",
                            style = TabularPriceStyle.copy(
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = tsColor,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.5.dp)
                        )
                    }
                    Icon(
                        imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = if (expanded) "Collapse Technical Score and Analysis" else "Expand Technical Score and Analysis",
                        tint = marketColors.subtleText,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // 8-Timeframe Matrix (1m, 5m, 10m, 15m, 30m, 1h, 1D, 1W)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        MultiTimeframeTechnicalCalculator.TIMEFRAME_ORDER.forEach { tf ->
                            val tfHub = TechnicalScoreHub.resolve(hubScores, symKey, tf)
                            val tfSummary = tfHub?.summary ?: effectiveSummaries[tf]
                            val tfDisplayScore = tfHub?.score ?: tfSummary?.score
                            val tfDisplayRating = tfHub?.scoreRating ?: tfSummary?.rating
                            val isSelected = selectedTf == tf
                            val (cellFg, cellBg, cellBorder) = when {
                                tfDisplayScore == null || tfDisplayRating == null -> Triple(
                                    marketColors.subtleText,
                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                    marketColors.cardBorder
                                )
                                tfDisplayScore >= 70 -> Triple(
                                    marketColors.strongGain,
                                    marketColors.gain.copy(alpha = 0.24f),
                                    marketColors.gain.copy(alpha = 0.58f)
                                )
                                tfDisplayScore >= 55 -> Triple(
                                    marketColors.gain,
                                    marketColors.gain.copy(alpha = 0.14f),
                                    marketColors.gain.copy(alpha = 0.36f)
                                )
                                tfDisplayScore >= 45 -> Triple(
                                    marketColors.signalAmber,
                                    marketColors.signalAmber.copy(alpha = 0.16f),
                                    marketColors.signalAmber.copy(alpha = 0.40f)
                                )
                                tfDisplayScore >= 30 -> Triple(
                                    marketColors.loss,
                                    marketColors.loss.copy(alpha = 0.17f),
                                    marketColors.loss.copy(alpha = 0.42f)
                                )
                                else -> Triple(
                                    marketColors.loss,
                                    marketColors.loss.copy(alpha = 0.28f),
                                    marketColors.loss.copy(alpha = 0.65f)
                                )
                            }

                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = cellBg,
                                tonalElevation = if (isSelected) 2.dp else 0.dp,
                                shadowElevation = if (isSelected) 2.dp else 0.dp,
                                border = BorderStroke(
                                    width = if (isSelected) 2.dp else 0.85.dp,
                                    color = if (isSelected) cellFg else cellBorder
                                ),
                                modifier = Modifier
                                    .width(54.dp)
                                    .clickable { selectedTf = tf }
                                    .testTag("mtf_ts_tf_${tf.lowercase(Locale.US)}")
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier.padding(vertical = 6.dp, horizontal = 3.dp)
                                ) {
                                    Text(
                                        text = tf,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold
                                        ),
                                        color = if (isSelected) cellFg else MaterialTheme.colorScheme.onSurface
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    if (tfDisplayScore != null && tfDisplayRating != null) {
                                        Text(
                                            text = "$tfDisplayScore",
                                            style = TabularPriceStyle.copy(
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.ExtraBold
                                            ),
                                            color = cellFg
                                        )
                                        Text(
                                            text = tfDisplayRating.shortCode,
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontSize = 9.sp,
                                                fontWeight = FontWeight.Bold
                                            ),
                                            color = cellFg,
                                            maxLines = 1
                                        )
                                    } else if (isLoadingMultiTimeframe) {
                                        CircularProgressIndicator(
                                            strokeWidth = 1.5.dp,
                                            modifier = Modifier
                                                .padding(vertical = 4.dp)
                                                .size(14.dp)
                                        )
                                    } else {
                                        Text(
                                            text = "—",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = marketColors.subtleText
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Active Timeframe Summary Breakdown (Oscillators vs Moving Averages)
                    if (activeSummary != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            ConsensusMiniBox(
                                title = "Oscillators (${activeSummary.timeframeLabel})",
                                buy = activeSummary.oscillatorBuy,
                                neutral = activeSummary.oscillatorNeutral,
                                sell = activeSummary.oscillatorSell,
                                modifier = Modifier.weight(1f)
                            )
                            ConsensusMiniBox(
                                title = "Moving Avgs (${activeSummary.timeframeLabel})",
                                buy = activeSummary.maBuy,
                                neutral = activeSummary.maNeutral,
                                sell = activeSummary.maSell,
                                modifier = Modifier.weight(1f)
                            )
                        }

                        // Toggleable Full Indicator Table
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(6.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                                .clickable { showAllIndicators = !showAllIndicators }
                                .padding(horizontal = 8.dp, vertical = 5.dp)
                                .testTag("mtf_ts_toggle_indicators"),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${activeSummary.timeframeLabel} Indicators (${activeSummary.readings.size}) • Oscillators & MAs",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold
                                ),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = if (showAllIndicators) "Hide ▴" else "Show All ▾",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = MaterialTheme.colorScheme.primary
                            )
                        }

                        AnimatedVisibility(visible = showAllIndicators) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                val oscReadings = remember(activeSummary) {
                                    activeSummary.readings.filter { it.isOscillator }
                                }
                                val maReadings = remember(activeSummary) {
                                    activeSummary.readings.filter { !it.isOscillator }
                                }

                                if (oscReadings.isNotEmpty()) {
                                    Text(
                                        text = "OSCILLATORS",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = 9.sp,
                                            fontWeight = FontWeight.Bold
                                        ),
                                        color = marketColors.subtleText,
                                        modifier = Modifier.padding(top = 2.dp)
                                    )
                                    oscReadings.forEach { r ->
                                        IndicatorReadingRow(r)
                                    }
                                }
                                if (maReadings.isNotEmpty()) {
                                    HorizontalDivider(
                                        color = marketColors.cardBorder.copy(alpha = 0.5f),
                                        modifier = Modifier.padding(vertical = 3.dp)
                                    )
                                    Text(
                                        text = "MOVING AVERAGES",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = 9.sp,
                                            fontWeight = FontWeight.Bold
                                        ),
                                        color = marketColors.subtleText
                                    )
                                    maReadings.forEach { r ->
                                        IndicatorReadingRow(r)
                                    }
                                }
                            }
                        }
                    } else if (breakdown != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            ConsensusMiniBox(
                                title = "Oscillators",
                                buy = breakdown.oscBuyCount,
                                neutral = breakdown.oscNeutralCount,
                                sell = breakdown.oscSellCount,
                                modifier = Modifier.weight(1f)
                            )
                            ConsensusMiniBox(
                                title = "Moving Avgs",
                                buy = breakdown.maBuyCount,
                                neutral = breakdown.maNeutralCount,
                                sell = breakdown.maSellCount,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    if (chartAnalysis != null) {
                        HorizontalDivider(
                            color = marketColors.cardBorder.copy(alpha = 0.55f),
                            modifier = Modifier.padding(vertical = 1.dp)
                        )
                        val (verdictFg, verdictBg) = if (chartAnalysis.isBullishBias) {
                            marketColors.gain to marketColors.gainContainer
                        } else {
                            marketColors.loss to marketColors.lossContainer
                        }
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("chart_analysis_expanded_body"),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Trend Summary",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold
                                    ),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Surface(shape = RoundedCornerShape(5.dp), color = verdictBg) {
                                    Text(
                                        text = chartAnalysis.trendVerdict,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = 9.sp,
                                            fontWeight = FontWeight.Bold
                                        ),
                                        color = verdictFg,
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.5.dp)
                                    )
                                }
                            }
                            Text(
                                text = "• ${chartAnalysis.maAlignment}",
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 10.5.sp),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "• ${chartAnalysis.vwapNote}",
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 10.5.sp),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "• ${chartAnalysis.rsiNote} | ${chartAnalysis.macdNote}",
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 10.5.sp),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 2.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                MergedPivotMiniItem("Low", chartAnalysis.periodLow, marketColors.loss)
                                MergedPivotMiniItem("S1", displayS1 ?: chartAnalysis.supportLevel, marketColors.gain)
                                MergedPivotMiniItem("R1", displayR1 ?: chartAnalysis.resistanceLevel, marketColors.loss)
                                MergedPivotMiniItem("High", chartAnalysis.periodHigh, marketColors.gain)
                            }
                        }
                    } else if (livePrice.isFinite() && livePrice > 0.0 && technicals.vwap.isFinite() && technicals.vwap > 0.0) {
                        val aboveVwap = livePrice >= technicals.vwap
                        Text(
                            text = "Live LTP ₹${Formatters.formatNumber(livePrice)} is ${if (aboveVwap) "above" else "below"} VWAP ₹${Formatters.formatNumber(technicals.vwap)} • RSI(14) ${String.format(Locale.US, "%.1f", technicals.rsi14)}",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                            color = marketColors.subtleText
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MergedPivotMiniItem(
    label: String,
    value: Double,
    color: Color
) {
    val marketColors = LocalMarketColors.current
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp, fontWeight = FontWeight.Medium),
            color = marketColors.subtleText
        )
        Text(
            text = if (value.isFinite() && value > 0.0) Formatters.formatInr(value) else "—",
            style = TabularPriceStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
            color = color
        )
    }
}

@Composable
private fun ConsensusMiniBox(
    title: String,
    buy: Int,
    neutral: Int,
    sell: Int,
    modifier: Modifier = Modifier
) {
    val marketColors = LocalMarketColors.current
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
        border = BorderStroke(0.5.dp, marketColors.cardBorder),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp, fontWeight = FontWeight.SemiBold),
                color = marketColors.subtleText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "B $buy",
                    style = TabularPriceStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold),
                    color = marketColors.gain
                )
                Text(
                    text = "N $neutral",
                    style = TabularPriceStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                    color = marketColors.signalAmber
                )
                Text(
                    text = "S $sell",
                    style = TabularPriceStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold),
                    color = marketColors.loss
                )
            }
        }
    }
}

@Composable
private fun IndicatorReadingRow(reading: com.example.domain.indicator.TechnicalIndicatorReading) {
    val marketColors = LocalMarketColors.current
    val (sigFg, sigBg) = when (reading.signal) {
        IndicatorSignal.BUY -> marketColors.gain to marketColors.gainContainer
        IndicatorSignal.NEUTRAL -> marketColors.signalAmber to marketColors.signalAmberContainer
        IndicatorSignal.SELL -> marketColors.loss to marketColors.lossContainer
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = reading.name,
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1.2f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = reading.formattedValue,
            style = TabularPriceStyle.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Medium),
            color = marketColors.subtleText,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(0.9f)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Surface(
            shape = RoundedCornerShape(4.dp),
            color = sigBg,
            modifier = Modifier.width(52.dp)
        ) {
            Text(
                text = reading.signal.label,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp, fontWeight = FontWeight.Bold),
                color = sigFg,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(vertical = 2.dp)
            )
        }
    }
}

private fun mtfScoreColors(
    rating: ScoreRating,
    marketColors: com.example.ui.theme.MarketColors
): Pair<Color, Color> = scoreColors(rating, marketColors)

/**
 * Margin Score (MS) Breakdown Card displaying OPM, Net Profit Margin, EBITDA Margin,
 * Sector Avg OPM, Margin vs Sector, and QoQ/YoY Margin Delta. Always expanded by default.
 */
@Composable
fun MarginScoreBreakdownCard(
    summary: MarginScoreSummary,
    symbol: String,
    opmYoyDeltaPct: Double? = null,
    rocePct: Double? = null,
    cfoToPat: Double? = null,
    interestCoverage: Double? = null,
    initiallyExpanded: Boolean = true,
    modifier: Modifier = Modifier
) {
    val marketColors = LocalMarketColors.current
    var expanded by rememberSaveable("ms_breakdown_expanded_$symbol") {
        mutableStateOf(initiallyExpanded)
    }

    val (msColor, msBg) = when {
        !summary.hasData -> marketColors.subtleText to MaterialTheme.colorScheme.surfaceVariant
        summary.rating == MarginScoreRating.STRONG || summary.rating == MarginScoreRating.GOOD ->
            marketColors.gain to marketColors.gainContainer
        summary.rating == MarginScoreRating.MODERATE ->
            marketColors.signalAmber to marketColors.signalAmberContainer
        else -> marketColors.loss to marketColors.lossContainer
    }

    val opmTint = when {
        summary.opmPct == null -> marketColors.subtleText
        summary.opmPct >= 15.0 -> marketColors.gain
        summary.opmPct >= 8.0 -> marketColors.signalAmber
        else -> marketColors.loss
    }
    val npmTint = when {
        summary.npmPct == null -> marketColors.subtleText
        summary.npmPct >= 10.0 -> marketColors.gain
        summary.npmPct >= 4.0 -> marketColors.signalAmber
        else -> marketColors.loss
    }
    val ebitdaTint = when {
        summary.ebitdaMarginPct == null -> marketColors.subtleText
        summary.ebitdaMarginPct >= 18.0 -> marketColors.gain
        summary.ebitdaMarginPct >= 10.0 -> marketColors.signalAmber
        else -> marketColors.loss
    }
    val vsSectorTint = when {
        summary.opmVsSectorPct == null -> marketColors.subtleText
        summary.opmVsSectorPct >= 0.0 -> marketColors.gain
        else -> marketColors.loss
    }
    val trendTint = when {
        summary.marginDeltaPct == null -> marketColors.subtleText
        summary.marginDeltaPct > 0.0 -> marketColors.gain
        summary.marginDeltaPct < 0.0 -> marketColors.loss
        else -> marketColors.signalAmber
    }
    val opmYoyVal = opmYoyDeltaPct?.takeIf { it.isFinite() }
    val opmYoyTint = when {
        opmYoyVal == null -> marketColors.subtleText
        opmYoyVal > 0.0 -> marketColors.gain
        opmYoyVal < 0.0 -> marketColors.loss
        else -> marketColors.signalAmber
    }
    val roceVal = rocePct?.takeIf { it.isFinite() }
    val roceTint = when {
        roceVal == null -> marketColors.subtleText
        roceVal >= 15.0 -> marketColors.gain
        roceVal >= 8.0 -> marketColors.signalAmber
        else -> marketColors.loss
    }
    val useCfoPat = cfoToPat != null && cfoToPat.isFinite()
    val thirdLabel = if (useCfoPat) "CFO / PAT" else "Int. Cov"
    val thirdValue = when {
        useCfoPat -> String.format(Locale.US, "%.2fx", cfoToPat)
        interestCoverage != null && interestCoverage.isFinite() -> String.format(Locale.US, "%.1fx", interestCoverage)
        else -> "N/A"
    }
    val thirdTint = when {
        useCfoPat -> when {
            cfoToPat!! >= 0.9 -> marketColors.gain
            cfoToPat >= 0.5 -> marketColors.signalAmber
            else -> marketColors.loss
        }
        interestCoverage != null && interestCoverage.isFinite() -> when {
            interestCoverage >= 4.0 -> marketColors.gain
            interestCoverage >= 2.0 -> marketColors.signalAmber
            else -> marketColors.loss
        }
        else -> marketColors.subtleText
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, marketColors.cardBorder),
        modifier = modifier
            .fillMaxWidth()
            .testTag("margin_score_breakdown_card")
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { expanded = !expanded }
                    .padding(vertical = 2.dp)
                    .testTag("ms_expand_toggle"),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Margin Score (MS)",
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!expanded) {
                        val subtitle = if (summary.hasData) {
                            buildList {
                                summary.opmPct?.let { add("OPM ${String.format(Locale.US, "%.1f%%", it)}") }
                                summary.npmPct?.let { add("NPM ${String.format(Locale.US, "%.1f%%", it)}") }
                                summary.ebitdaMarginPct?.let { add("EBITDA ${String.format(Locale.US, "%.1f%%", it)}") }
                            }.joinToString(" • ").ifBlank { "Operating & net profitability quality" }
                        } else {
                            "Operating & net margin data pending financial sync"
                        }
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                            color = marketColors.subtleText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Spacer(modifier = Modifier.width(6.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    AnimatedScoreBadgeSurface(
                        valueKey = summary.takeIf { it.hasData }?.score,
                        targetContainerColor = msBg,
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = if (summary.hasData) "${summary.score} • ${summary.rating.label}" else "—",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = msColor,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                        )
                    }
                    Icon(
                        imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = if (expanded) "Collapse Margin Score" else "Expand Margin Score",
                        tint = marketColors.subtleText,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        MarginMetricTile(
                            label = "OPM %",
                            value = summary.opmPct?.let { String.format(Locale.US, "%.2f%%", it) } ?: "N/A",
                            accent = opmTint,
                            tinted = summary.opmPct != null,
                            modifier = Modifier.weight(1f)
                        )
                        MarginMetricTile(
                            label = "NPM %",
                            value = summary.npmPct?.let { String.format(Locale.US, "%.2f%%", it) } ?: "N/A",
                            accent = npmTint,
                            tinted = summary.npmPct != null,
                            modifier = Modifier.weight(1f)
                        )
                        MarginMetricTile(
                            label = "EBITDA %",
                            value = summary.ebitdaMarginPct?.let { String.format(Locale.US, "%.2f%%", it) } ?: "N/A",
                            accent = ebitdaTint,
                            tinted = summary.ebitdaMarginPct != null,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        MarginMetricTile(
                            label = "Sector OPM",
                            value = summary.sectorAvgOpmPct?.let { String.format(Locale.US, "%.1f%%", it) } ?: "N/A",
                            accent = MaterialTheme.colorScheme.onSurface,
                            tinted = false,
                            modifier = Modifier.weight(1f)
                        )
                        MarginMetricTile(
                            label = "vs Sector",
                            value = summary.opmVsSectorPct?.let { Formatters.formatSignedPercent(it) } ?: "N/A",
                            accent = vsSectorTint,
                            tinted = summary.opmVsSectorPct != null,
                            modifier = Modifier.weight(1f)
                        )
                        MarginMetricTile(
                            label = "Margin Trend",
                            value = summary.marginDeltaPct?.let { Formatters.formatSignedPercent(it) } ?: "N/A",
                            accent = trendTint,
                            tinted = summary.marginDeltaPct != null,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        MarginMetricTile(
                            label = "OPM YoY Δ",
                            value = opmYoyVal?.let { Formatters.formatSignedPercent(it) } ?: "N/A",
                            accent = opmYoyTint,
                            tinted = opmYoyVal != null,
                            modifier = Modifier.weight(1f)
                        )
                        MarginMetricTile(
                            label = "ROCE %",
                            value = roceVal?.let { String.format(Locale.US, "%.1f%%", it) } ?: "N/A",
                            accent = roceTint,
                            tinted = roceVal != null,
                            modifier = Modifier.weight(1f)
                        )
                        MarginMetricTile(
                            label = thirdLabel,
                            value = thirdValue,
                            accent = thirdTint,
                            tinted = thirdValue != "N/A",
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MarginMetricTile(
    label: String,
    value: String,
    accent: Color,
    tinted: Boolean = false,
    modifier: Modifier = Modifier
) {
    val marketColors = LocalMarketColors.current
    val bgColor = if (tinted) {
        accent.copy(alpha = 0.14f)
    } else {
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
    }
    val borderColor = if (tinted) {
        accent.copy(alpha = 0.28f)
    } else {
        marketColors.cardBorder
    }
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = bgColor,
        border = BorderStroke(0.6.dp, borderColor),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                color = marketColors.subtleText,
                maxLines = 1
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = value,
                style = TabularPriceStyle.copy(fontSize = 11.5.sp, fontWeight = FontWeight.Bold),
                color = accent,
                maxLines = 1
            )
        }
    }
}
