package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.ShowChart
import androidx.compose.material.icons.rounded.WarningAmber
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.local.FastLocalStateStore
import com.example.data.repository.MasterVolumeGainerHub
import com.example.domain.indicator.MvgDataConfidence
import com.example.domain.indicator.MvgPressureStatus
import com.example.domain.indicator.MvgResult
import com.example.domain.indicator.MvgSymbolSnapshot
import com.example.domain.indicator.MvgTimeframe
import com.example.ui.theme.LocalMarketColors
import com.example.ui.theme.MarketColors
import com.example.ui.theme.TabularPriceStyle
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Shared AMOLED-friendly color mapping for MVG UI surfaces.
 *
 * CRITICAL: Colours strictly follow [MvgPressureStatus] — NEVER score magnitude alone!
 * A high-volume selloff can have `score = 85` and `pressureStatus = STRONG_SELLING`,
 * which MUST render in RED.
 */
fun mvgPressureColors(
    status: MvgPressureStatus?,
    marketColors: MarketColors,
    isDark: Boolean
): Pair<Color, Color> = when (status) {
    MvgPressureStatus.STRONG_BUYING ->
        (if (isDark) Color(0xFF34D399) else Color(0xFF047857)) to
            (if (isDark) Color(0xFF064E3B).copy(alpha = 0.72f) else Color(0xFFD1FAE5))
    MvgPressureStatus.BUYING ->
        (if (isDark) Color(0xFF4ADE80) else Color(0xFF15803D)) to
            (if (isDark) Color(0xFF14532D).copy(alpha = 0.60f) else Color(0xFFDCFCE7))
    MvgPressureStatus.NEUTRAL ->
        (if (isDark) Color(0xFFFBBF24) else Color(0xFFB45309)) to
            (if (isDark) Color(0xFF78350F).copy(alpha = 0.45f) else Color(0xFFFEF3C7))
    MvgPressureStatus.SELLING ->
        (if (isDark) Color(0xFFFB7185) else Color(0xFFBE123C)) to
            (if (isDark) Color(0xFF4C0519).copy(alpha = 0.60f) else Color(0xFFFFE4E6))
    MvgPressureStatus.STRONG_SELLING ->
        (if (isDark) Color(0xFFF87171) else Color(0xFFB91C1C)) to
            (if (isDark) Color(0xFF451A1A).copy(alpha = 0.72f) else Color(0xFFFEE2E2))
    MvgPressureStatus.UNAVAILABLE, null ->
        marketColors.subtleText to (if (isDark) Color(0xFF1E232A) else Color(0xFFF1F5F9))
}

fun mvgConfidenceColor(
    confidence: MvgDataConfidence?,
    marketColors: MarketColors,
    isDark: Boolean
): Color = when (confidence) {
    MvgDataConfidence.HIGH -> if (isDark) Color(0xFF34D399) else Color(0xFF047857)
    MvgDataConfidence.MEDIUM -> if (isDark) Color(0xFFFBBF24) else Color(0xFFB45309)
    MvgDataConfidence.LOW -> if (isDark) Color(0xFFFB923C) else Color(0xFFC2410C)
    MvgDataConfidence.UNAVAILABLE, null -> marketColors.subtleText
}

private fun formatMvgTimestamp(timestampSec: Long): String {
    if (timestampSec <= 0L) return "N/A"
    return runCatching {
        val sdf = SimpleDateFormat("dd MMM HH:mm", Locale.US)
        sdf.format(Date(timestampSec * 1000L))
    }.getOrDefault("N/A")
}

/**
 * Compact single-row horizontal `MVG` strip across all 8 canonical timeframes
 * (`1m | 5m | 10m | 15m | 30m | 1h | 1D | 1W`).
 * Badge color strictly follows [MvgPressureStatus].
 */
@Composable
fun MvgMtfStrip(
    ticker: String,
    snapshot: MvgSymbolSnapshot?,
    modifier: Modifier = Modifier,
    selectedTimeframe: MvgTimeframe? = null,
    onSelectTimeframe: ((MvgTimeframe) -> Unit)? = null
) {
    val marketColors = LocalMarketColors.current
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f

    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "MVG",
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 9.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 0.4.sp
            ),
            color = marketColors.subtleText,
            modifier = Modifier.padding(end = 2.dp)
        )
        MvgTimeframe.entries.forEach { tf ->
            val res = snapshot?.forTimeframe(tf)
            val status = res?.pressureStatus ?: MvgPressureStatus.UNAVAILABLE
            val (fg, bg) = mvgPressureColors(status, marketColors, isDark)
            val isSelected = selectedTimeframe == tf
            Surface(
                shape = RoundedCornerShape(6.dp),
                color = bg,
                border = if (isSelected) {
                    BorderStroke(1.dp, fg)
                } else {
                    BorderStroke(0.5.dp, fg.copy(alpha = 0.25f))
                },
                modifier = Modifier
                    .testTag("mvg_strip_${ticker}_${tf.key}")
                    .then(
                        if (onSelectTimeframe != null) Modifier.clickable { onSelectTimeframe(tf) }
                        else Modifier
                    )
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.5.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = tf.shortLabel,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 8.5.sp,
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = marketColors.subtleText,
                        maxLines = 1
                    )
                    Text(
                        text = MasterVolumeGainerHub.formatScore(res?.score),
                        style = TabularPriceStyle.copy(
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.ExtraBold
                        ),
                        color = fg,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

/**
 * Full transparent **Master Volume Gainer (MVG)** card for Stock Details & Analyze Sheet.
 * Displays:
 * 1. Primary trio: **MVG Score (`0–100`)**, **Pressure Status**, **Data Confidence** (+ Stale badge)
 * 2. Directional Bullish vs Bearish scores
 * 3. 8-TF selector grid colored strictly by [MvgPressureStatus]
 * 4. Expandable component breakdown (Immediate/Sustained Volume & Momentum, CLV, VWAP position,
 *    Volume-Price Confirmation, Overextension Penalty, Candle count & Timestamp).
 */
@Composable
fun MvgDetailCard(
    symbol: String,
    snapshot: MvgSymbolSnapshot?,
    modifier: Modifier = Modifier,
    onTimeframeSelected: ((MvgTimeframe) -> Unit)? = null
) {
    val context = LocalContext.current
    val store = remember(context) { FastLocalStateStore(context.applicationContext) }
    LaunchedEffect(store) {
        MasterVolumeGainerHub.attachPreferencesStore(store)
    }
    val selectedTf by MasterVolumeGainerHub.globalTimeframe.collectAsStateWithLifecycle()
    val marketColors = LocalMarketColors.current
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    var showBreakdown by rememberSaveable(symbol) { mutableStateOf(true) }

    val activeRes: MvgResult? = snapshot?.forTimeframe(selectedTf)
    val activeStatus = activeRes?.pressureStatus ?: MvgPressureStatus.UNAVAILABLE
    val (statusFg, statusBg) = mvgPressureColors(activeStatus, marketColors, isDark)
    val confColor = mvgConfidenceColor(activeRes?.confidence, marketColors, isDark)

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("mvg_detail_card"),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Header row: Title + Stale indicator + Active TF Score badge
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ShowChart,
                        contentDescription = "Master Volume Gainer",
                        tint = statusFg,
                        modifier = Modifier.size(18.dp)
                    )
                    Column {
                        Text(
                            text = "Master Volume Gainer (MVG)",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "${selectedTf.label} • ${activeRes?.candleCount ?: 0} bars • ${formatMvgTimestamp(activeRes?.lastCandleTimestampSec ?: 0L)}",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = marketColors.subtleText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (activeRes?.isStale == true) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = if (isDark) Color(0xFF78350F).copy(alpha = 0.55f) else Color(0xFFFEF3C7)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.WarningAmber,
                                contentDescription = "Stale candle data",
                                tint = if (isDark) Color(0xFFFBBF24) else Color(0xFFB45309),
                                modifier = Modifier.size(11.dp)
                            )
                            Text(
                                text = "STALE",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = if (isDark) Color(0xFFFBBF24) else Color(0xFFB45309)
                            )
                        }
                    }
                }
            }

            // Three separate mandatory outputs: Score | Pressure Status | Data Confidence
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(10.dp),
                    color = statusBg,
                    border = BorderStroke(0.75.dp, statusFg.copy(alpha = 0.35f))
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = "MVG SCORE",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                            color = marketColors.subtleText
                        )
                        Text(
                            text = MasterVolumeGainerHub.formatScore(activeRes?.score),
                            style = TabularPriceStyle.copy(fontSize = 19.sp, fontWeight = FontWeight.ExtraBold),
                            color = statusFg
                        )
                    }
                }
                Surface(
                    modifier = Modifier.weight(1.3f),
                    shape = RoundedCornerShape(10.dp),
                    color = statusBg,
                    border = BorderStroke(0.75.dp, statusFg.copy(alpha = 0.35f))
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = "PRESSURE STATUS",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                            color = marketColors.subtleText
                        )
                        Text(
                            text = activeStatus.label,
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.ExtraBold),
                            color = statusFg,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Surface(
                    modifier = Modifier.weight(0.95f),
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(0.6.dp, confColor.copy(alpha = 0.35f))
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = "CONFIDENCE",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                            color = marketColors.subtleText
                        )
                        Text(
                            text = (activeRes?.confidence ?: MvgDataConfidence.UNAVAILABLE).label,
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.ExtraBold),
                            color = confColor,
                            maxLines = 1
                        )
                    }
                }
            }

            // Directional Bullish vs Bearish Scores
            if (activeRes != null && activeRes.hasData) {
                val bullFg = if (isDark) Color(0xFF34D399) else Color(0xFF047857)
                val bearFg = if (isDark) Color(0xFFF87171) else Color(0xFFB91C1C)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Bullish", style = MaterialTheme.typography.labelSmall, color = marketColors.subtleText)
                            Text(
                                text = "${activeRes.bullishScore ?: "N/A"}",
                                style = TabularPriceStyle.copy(fontWeight = FontWeight.Bold, fontSize = 12.sp),
                                color = bullFg
                            )
                        }
                    }
                    Surface(
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Bearish", style = MaterialTheme.typography.labelSmall, color = marketColors.subtleText)
                            Text(
                                text = "${activeRes.bearishScore ?: "N/A"}",
                                style = TabularPriceStyle.copy(fontWeight = FontWeight.Bold, fontSize = 12.sp),
                                color = bearFg
                            )
                        }
                    }
                }
            }

            // 8-Timeframe Selector Grid (color strictly follows MvgPressureStatus!)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                MvgTimeframe.entries.forEach { tf ->
                    val tfRes = snapshot?.forTimeframe(tf)
                    val (fg, bg) = mvgPressureColors(tfRes?.pressureStatus, marketColors, isDark)
                    val isSelected = tf == selectedTf
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = bg,
                        border = BorderStroke(if (isSelected) 1.25.dp else 0.6.dp, if (isSelected) fg else fg.copy(alpha = 0.25f)),
                        modifier = Modifier
                            .testTag("mvg_tf_pill_${tf.key}")
                            .clickable {
                                MasterVolumeGainerHub.setGlobalTimeframe(tf, store)
                                onTimeframeSelected?.invoke(tf)
                            }
                    ) {
                        Column(
                            modifier = Modifier
                                .width(44.dp)
                                .padding(vertical = 5.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = tf.shortLabel,
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.SemiBold),
                                color = marketColors.subtleText
                            )
                            Text(
                                text = MasterVolumeGainerHub.formatScore(tfRes?.score),
                                style = TabularPriceStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.ExtraBold),
                                color = fg,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            }

            // Component Breakdown toggle
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showBreakdown = !showBreakdown }
                    .padding(vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Signal Breakdown & Overextension",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Icon(
                    imageVector = if (showBreakdown) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = if (showBreakdown) "Collapse breakdown" else "Expand breakdown",
                    tint = marketColors.subtleText,
                    modifier = Modifier.size(18.dp)
                )
            }

            AnimatedVisibility(visible = showBreakdown) {
                if (activeRes == null || !activeRes.hasData) {
                    Text(
                        text = "Insufficient verified OHLCV candles (${activeRes?.candleCount ?: 0}/6 min) for ${selectedTf.label}. Displaying N/A without synthetic data.",
                        style = MaterialTheme.typography.bodySmall,
                        color = marketColors.subtleText
                    )
                } else {
                    val c = activeRes.components
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        MvgMetricRow("Immediate Vol Ratio", c.immediateVolumeRatio?.let { String.format(Locale.US, "%.2fx", it) } ?: "N/A")
                        MvgMetricRow(
                            "Sustained Vol (${c.sustainedWindowBars} vs ${c.sustainedWindowBars})",
                            c.sustainedVolumeRatio?.let { String.format(Locale.US, "%.2fx", it) } ?: "N/A"
                        )
                        MvgMetricRow("Immediate Mom (ATR)", c.immediateMomentumAtr?.let { String.format(Locale.US, "%+.2f", it) } ?: "N/A")
                        MvgMetricRow("Sustained Mom (ATR)", c.sustainedMomentumAtr?.let { String.format(Locale.US, "%+.2f", it) } ?: "N/A")
                        MvgMetricRow("Candle Strength (CLV)", c.candleStrengthClv?.let { String.format(Locale.US, "%+.2f", it) } ?: "N/A")
                        MvgMetricRow("VWAP Distance (ATR)", c.vwapPositionAtr?.let { String.format(Locale.US, "%+.2f", it) } ?: "N/A")
                        MvgMetricRow("Vol-Price Confirm", c.volumePriceConfirmation?.let { String.format(Locale.US, "%+.2f", it) } ?: "N/A")
                        MvgMetricRow(
                            "Overextension Penalty",
                            String.format(Locale.US, "-%.1f pts", c.overextensionPenalty),
                            valueColor = if (c.overextensionPenalty >= 6.0) {
                                if (isDark) Color(0xFFFB923C) else Color(0xFFC2410C)
                            } else marketColors.subtleText
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "Note: Buying/Selling Pressure is inferred from OHLCV candles and VWAP position (not tick-level order-flow).",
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
private fun MvgMetricRow(
    label: String,
    value: String,
    valueColor: Color? = null
) {
    val marketColors = LocalMarketColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = marketColors.subtleText
        )
        Text(
            text = value,
            style = TabularPriceStyle.copy(fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold),
            color = valueColor ?: MaterialTheme.colorScheme.onSurface
        )
    }
}
