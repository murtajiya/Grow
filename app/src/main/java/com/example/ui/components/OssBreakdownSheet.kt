package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.indicator.ComponentScoreBreakdown
import com.example.domain.indicator.OssBreakdown
import com.example.domain.indicator.ScoreFactorBreakdown
import com.example.ui.theme.LocalMarketColors
import com.example.ui.theme.TabularPriceStyle
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Compact dark/light M3 bottom sheet showing the exact mathematical breakdown behind
 * **OSS** or any component score (`FS`, `VAL`, `MS`, `RS`, `SS`, `TS`, `MAS`), including
 * actual values, deltas, internal weights, contributions, timestamps, and honest `N/A` notes.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OssBreakdownSheet(
    ticker: String,
    selectedCode: String,
    ossBreakdown: OssBreakdown,
    onDismiss: () -> Unit
) {
    val marketColors = LocalMarketColors.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val isOssRoot = selectedCode.equals("OSS", ignoreCase = true)
    val comp: ComponentScoreBreakdown? = if (isOssRoot) null else ossBreakdown.components[selectedCode.uppercase(Locale.US)]
    val displayScore = if (isOssRoot) ossBreakdown.ossScore else comp?.score
    val accentColor = when {
        displayScore == null -> marketColors.subtleText
        displayScore >= 70 -> marketColors.gain
        displayScore >= 45 -> marketColors.signalAmber
        else -> marketColors.loss
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.testTag("oss_breakdown_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 14.dp)
                .padding(bottom = 16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    val displayCode = if (selectedCode.equals("TS", ignoreCase = true)) "TS (1D)" else selectedCode
                    Text(
                        text = if (isOssRoot) {
                            "$ticker • Overall Stock Score (OSS)"
                        } else {
                            "$ticker • ${comp?.title ?: displayCode}"
                        },
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (isOssRoot) {
                            ossBreakdown.formulaSummary
                        } else {
                            comp?.sourceLabel ?: "Cached Feed"
                        },
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = marketColors.subtleText,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = accentColor.copy(alpha = 0.16f),
                    border = BorderStroke(0.75.dp, accentColor.copy(alpha = 0.45f))
                ) {
                    Text(
                        text = displayScore?.let { "$it / 100" } ?: "N/A",
                        style = TabularPriceStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold),
                        color = accentColor,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close breakdown",
                        tint = marketColors.subtleText
                    )
                }
            }

            // Timestamps row (Live Market vs Quarterly Fundamental / Shareholding)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                TimestampBadge(
                    label = "Live",
                    timeText = formatShortTs(ossBreakdown.liveMarketTimestampMillis),
                    modifier = Modifier.weight(1f)
                )
                TimestampBadge(
                    label = "Fundamentals",
                    timeText = formatShortTs(ossBreakdown.fundamentalTimestampMillis),
                    modifier = Modifier.weight(1f)
                )
                TimestampBadge(
                    label = "Shareholding",
                    timeText = formatShortTs(ossBreakdown.shareholdingTimestampMillis),
                    modifier = Modifier.weight(1f)
                )
            }

            // Warnings
            val activeWarnings = if (isOssRoot) {
                ossBreakdown.warnings
            } else {
                listOfNotNull(
                    comp?.missingDataWarning,
                    if (comp?.isDataStale == true) "Underlying source data may be stale" else null
                )
            }
            if (activeWarnings.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = marketColors.signalAmber.copy(alpha = 0.12f),
                    border = BorderStroke(0.75.dp, marketColors.signalAmber.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        activeWarnings.forEach { w ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.WarningAmber,
                                    contentDescription = null,
                                    tint = marketColors.signalAmber,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = w,
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                    color = marketColors.signalAmber
                                )
                            }
                        }
                    }
                }
            }

            if (isOssRoot) {
                OssReconciliationTable(ossBreakdown = ossBreakdown)
            } else if (comp != null) {
                if (comp.formulaNote.isNotBlank()) {
                    Row(
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                RoundedCornerShape(8.dp)
                            )
                            .padding(horizontal = 10.dp, vertical = 7.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Info,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .padding(top = 1.dp)
                                .size(13.dp)
                        )
                        Text(
                            text = comp.formulaNote,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, lineHeight = 14.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                FactorBreakdownTable(factors = comp.factors)
            }
        }
    }
}

@Composable
private fun TimestampBadge(
    label: String,
    timeText: String,
    modifier: Modifier = Modifier
) {
    val marketColors = LocalMarketColors.current
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
        border = BorderStroke(0.5.dp, marketColors.cardBorder),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp),
                color = marketColors.subtleText,
                maxLines = 1
            )
            Text(
                text = timeText,
                style = TabularPriceStyle.copy(fontSize = 9.sp, fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun OssReconciliationTable(ossBreakdown: OssBreakdown) {
    val marketColors = LocalMarketColors.current
    val order = listOf("FS", "MS", "RS", "SS", "TS")
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f),
        border = BorderStroke(0.75.dp, marketColors.cardBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Component", style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp, fontWeight = FontWeight.Bold), color = marketColors.subtleText, modifier = Modifier.weight(1.5f))
                Text("Score", style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp, fontWeight = FontWeight.Bold), color = marketColors.subtleText, textAlign = TextAlign.End, modifier = Modifier.weight(0.65f))
                Text("Wt", style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp, fontWeight = FontWeight.Bold), color = marketColors.subtleText, textAlign = TextAlign.End, modifier = Modifier.weight(0.55f))
                Text("Contrib", style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp, fontWeight = FontWeight.Bold), color = marketColors.subtleText, textAlign = TextAlign.End, modifier = Modifier.weight(0.75f))
            }
            HorizontalDivider(thickness = 0.5.dp, color = marketColors.cardBorder)
            var sumContrib = 0.0
            order.forEach { code ->
                val c = ossBreakdown.components[code]
                val sc = c?.score
                val contrib = c?.weightedContribution
                if (contrib != null) sumContrib += contrib
                val rowColor = when {
                    sc == null -> marketColors.subtleText
                    sc >= 70 -> marketColors.gain
                    sc >= 45 -> marketColors.signalAmber
                    else -> marketColors.loss
                }
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1.5f)) {
                        Text(
                            text = "${if (code == "TS") "TS (1D)" else code} — ${c?.title ?: code}",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        val ratingText = c?.ratingLabel ?: "N/A"
                        val (pillFg, pillBg) = ossSignalBadgeColors(ratingText, marketColors, fallbackScore = sc)
                        OssSignalPill(label = ratingText, fg = pillFg, bg = pillBg)
                    }
                    Text(
                        text = sc?.toString() ?: "N/A",
                        style = TabularPriceStyle.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Bold),
                        color = rowColor,
                        textAlign = TextAlign.End,
                        modifier = Modifier.weight(0.65f)
                    )
                    Text(
                        text = "${(ossBreakdown.weights.weightFor(code) * 100.0).toInt()}%",
                        style = TabularPriceStyle.copy(fontSize = 10.sp),
                        color = marketColors.subtleText,
                        textAlign = TextAlign.End,
                        modifier = Modifier.weight(0.55f)
                    )
                    Text(
                        text = contrib?.let { String.format(Locale.US, "%.1f", it) } ?: "—",
                        style = TabularPriceStyle.copy(fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.End,
                        modifier = Modifier.weight(0.75f)
                    )
                }
            }
            HorizontalDivider(thickness = 0.75.dp, color = marketColors.cardBorder)
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = if (ossBreakdown.isPartial) "Reconciled OSS (Partial ${ossBreakdown.confidencePct}%)" else "Reconciled OSS",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Bold),
                    modifier = Modifier.weight(2.15f)
                )
                Text(
                    text = "100%",
                    style = TabularPriceStyle.copy(fontSize = 9.5.sp),
                    color = marketColors.subtleText,
                    textAlign = TextAlign.End,
                    modifier = Modifier.weight(0.55f)
                )
                Text(
                    text = if (ossBreakdown.ossScore != null) String.format(Locale.US, "%.1f", sumContrib) else "—",
                    style = TabularPriceStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.primary,
                    textAlign = TextAlign.End,
                    modifier = Modifier.weight(0.75f)
                )
            }
        }
    }

    // Side-by-side audit note: Valuation subscore & Legacy TOT comparison
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f),
        border = BorderStroke(0.5.dp, marketColors.cardBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text("Valuation Subscore (inside FS)", style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp), color = marketColors.subtleText)
                Text(
                    text = ossBreakdown.valuationSubscore?.let { "$it / 100" } ?: "N/A",
                    style = TabularPriceStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold)
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text("Legacy TOT (5-pillar)", style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp), color = marketColors.subtleText)
                Text(
                    text = ossBreakdown.legacyTotScore?.let {
                        val delta = if (ossBreakdown.ossScore != null) ossBreakdown.ossScore - it else 0
                        "$it (${if (delta >= 0) "+$delta" else "$delta"} vs OSS)"
                    } ?: "N/A",
                    style = TabularPriceStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold)
                )
            }
        }
    }
    Text(
        text = "Zero-duplication: TS excludes EMA/SMA 10–200 (scored strictly in MAS). Valuation is folded into FS only.",
        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
        color = marketColors.subtleText
    )
}

@Composable
private fun FactorBreakdownTable(factors: List<ScoreFactorBreakdown>) {
    val marketColors = LocalMarketColors.current
    if (factors.isEmpty()) {
        Text(
            text = "N/A — No factor details cached yet.",
            style = MaterialTheme.typography.labelSmall,
            color = marketColors.subtleText
        )
        return
    }
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f),
        border = BorderStroke(0.75.dp, marketColors.cardBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            factors.forEachIndexed { idx, f ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1.45f)) {
                        Text(
                            text = f.name,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold
                            ),
                            color = if (f.isAvailable) MaterialTheme.colorScheme.onSurface else marketColors.subtleText
                        )
                        val meta = buildList {
                            f.internalWeightPct?.let { add("Wt ${it.toInt()}%") }
                            add(f.source)
                        }.joinToString(" • ")
                        Text(
                            text = meta,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp),
                            color = marketColors.subtleText
                        )
                        if (!f.warningNote.isNullOrBlank()) {
                            Text(
                                text = f.warningNote,
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp),
                                color = if (f.isAvailable) marketColors.subtleText else marketColors.signalAmber
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Column(
                        horizontalAlignment = Alignment.End,
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = Modifier.weight(1.1f)
                    ) {
                        val (primaryValue, badgeText) = splitValueAndSignalBadge(f.actualValue)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            if (primaryValue.isNotBlank()) {
                                Text(
                                    text = primaryValue,
                                    style = TabularPriceStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                                    color = if (f.isAvailable) MaterialTheme.colorScheme.onSurface else marketColors.subtleText,
                                    textAlign = TextAlign.End,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (badgeText != null) {
                                val (fg, bg) = ossSignalBadgeColors(badgeText, marketColors)
                                OssSignalPill(label = badgeText, fg = fg, bg = bg)
                            }
                        }
                        if (!f.deltaText.isNullOrBlank()) {
                            val (deltaFg, deltaBg) = ossSignalBadgeColors(f.deltaText, marketColors)
                            if (f.deltaText.contains("↑") || f.deltaText.contains("↓") ||
                                f.deltaText.contains("Strong", true) || f.deltaText.contains("Weak", true)
                            ) {
                                OssSignalPill(label = f.deltaText, fg = deltaFg, bg = deltaBg)
                            } else {
                                Text(
                                    text = f.deltaText,
                                    style = TabularPriceStyle.copy(fontSize = 8.5.sp),
                                    color = marketColors.subtleText,
                                    textAlign = TextAlign.End
                                )
                            }
                        }
                        if (f.contribution != null) {
                            val sign = if (f.contribution >= 0.0) "+" else ""
                            val cFg = when {
                                f.contribution > 0.0 -> marketColors.gain
                                f.contribution < 0.0 -> marketColors.loss
                                else -> marketColors.signalAmber
                            }
                            OssSignalPill(
                                label = "Impact $sign${String.format(Locale.US, "%.1f", f.contribution)}",
                                fg = cFg,
                                bg = cFg.copy(alpha = 0.14f)
                            )
                        }
                    }
                }
                if (idx != factors.lastIndex) {
                    HorizontalDivider(thickness = 0.5.dp, color = marketColors.cardBorder.copy(alpha = 0.7f))
                }
            }
        }
    }
}

@Composable
private fun OssSignalPill(
    label: String,
    fg: androidx.compose.ui.graphics.Color,
    bg: androidx.compose.ui.graphics.Color
) {
    Surface(
        shape = RoundedCornerShape(5.dp),
        color = bg,
        border = BorderStroke(0.55.dp, fg.copy(alpha = 0.35f))
    ) {
        Text(
            text = label,
            style = TabularPriceStyle.copy(
                fontSize = 8.5.sp,
                lineHeight = 10.sp,
                fontWeight = FontWeight.Bold
            ),
            color = fg,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.5.dp)
        )
    }
}

/**
 * Extracts a trailing `(Signal)` or standalone status keyword from a factor's `actualValue` so
 * numeric values stay cleanly aligned next to a compact color-coded badge pill on the right edge.
 */
private fun splitValueAndSignalBadge(raw: String): Pair<String, String?> {
    val trimmed = raw.trim()
    if (trimmed.isEmpty() || trimmed.equals("N/A", ignoreCase = true) || trimmed == "—") {
        return trimmed to null
    }
    val parenMatch = Regex("^(.*?)\\s*\\(([^()]+)\\)\\s*$").matchEntire(trimmed)
    if (parenMatch != null) {
        val left = parenMatch.groupValues[1].trim()
        val inside = parenMatch.groupValues[2].trim()
        if (isStatusKeyword(inside)) {
            return left to inside
        }
    }
    if (isStatusKeyword(trimmed)) {
        return "" to trimmed
    }
    return trimmed to null
}

private fun isStatusKeyword(text: String): Boolean {
    val lower = text.trim().lowercase(Locale.US)
    if (lower.length > 22) return false
    return lower.contains("buy") ||
        lower.contains("sell") ||
        lower.contains("neutral") ||
        lower.contains("strong") ||
        lower.contains("weak") ||
        lower.contains("high") ||
        lower.contains("low") ||
        lower.contains("bull") ||
        lower.contains("bear") ||
        lower.contains("mod") ||
        lower.contains("balanced") ||
        lower.contains("rich") ||
        lower.contains("attr") ||
        lower.contains("fair") ||
        lower.contains("mixed") ||
        lower.contains("accum") ||
        lower.contains("dist") ||
        lower.contains("above") ||
        lower.contains("below") ||
        lower.contains("↑") ||
        lower.contains("↓")
}

private fun ossSignalBadgeColors(
    text: String,
    marketColors: com.example.ui.theme.MarketColors,
    fallbackScore: Int? = null
): Pair<androidx.compose.ui.graphics.Color, androidx.compose.ui.graphics.Color> {
    val lower = text.trim().lowercase(Locale.US)
    val fg = when {
        lower.contains("sell") ||
            lower.contains("weak") ||
            lower.contains("rich") ||
            lower.contains("bear") ||
            lower.contains("dist") ||
            lower.contains("below") ||
            lower.contains("decline") ||
            lower.contains("↓") -> marketColors.loss
        lower.contains("buy") ||
            lower.contains("strong") ||
            lower.contains("high") ||
            lower.contains("bull") ||
            lower.contains("attr") ||
            lower.contains("accum") ||
            lower.contains("above") ||
            lower.contains("expand") ||
            lower.contains("↑") -> marketColors.gain
        lower.contains("neutral") ||
            lower.contains("mod") ||
            lower.contains("balanced") ||
            lower.contains("fair") ||
            lower.contains("mixed") ||
            lower.contains("flat") -> marketColors.signalAmber
        fallbackScore != null && fallbackScore >= 70 -> marketColors.gain
        fallbackScore != null && fallbackScore >= 45 -> marketColors.signalAmber
        fallbackScore != null -> marketColors.loss
        else -> marketColors.subtleText
    }
    return fg to fg.copy(alpha = 0.14f)
}

private fun formatShortTs(tsMillis: Long): String {
    if (tsMillis <= 0L) return "N/A"
    return runCatching {
        SimpleDateFormat("dd MMM HH:mm", Locale.US).format(Date(tsMillis))
    }.getOrDefault("N/A")
}
