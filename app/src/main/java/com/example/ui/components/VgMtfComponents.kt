package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.rounded.ShowChart
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.HorizontalDivider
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
import com.example.data.repository.UnifiedVolumeGainerEngine
import com.example.data.repository.UnifiedVolumeGainerSnapshot
import com.example.data.repository.VgTimeframe
import com.example.data.repository.VolumeGainerEngine
import com.example.data.repository.VolumeGainerMetric
import com.example.ui.theme.LocalMarketColors
import com.example.ui.theme.MarketColors
import com.example.ui.theme.TabularPriceStyle
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Shared AMOLED-friendly heatmap colors for UVGE `0..100` price-confirmed scores across Portfolio
 * Cards, Table View columns, Peer Comparison, and Stock Detail:
 * - Strong Bullish Emerald `>= 75`
 * - Bullish Green / Teal `60–74`
 * - Neutral / Mild Amber `40–59`
 * - Bearish / Distribution Red `< 40`
 * - Muted neutral when unavailable (`null`)
 */
fun vgMtfHeatmapColors(
    score: Int?,
    marketColors: MarketColors,
    isDark: Boolean
): Pair<Color, Color> = when {
    score == null -> marketColors.subtleText to (if (isDark) Color(0xFF1A1F26) else Color(0xFFF1F5F9))
    score >= 75 -> (if (isDark) Color(0xFF34D399) else Color(0xFF047857)) to
        (if (isDark) Color(0xFF064E3B).copy(alpha = 0.72f) else Color(0xFFD1FAE5))
    score >= 60 -> (if (isDark) Color(0xFF2DD4BF) else Color(0xFF0F766E)) to
        (if (isDark) Color(0xFF134E4A).copy(alpha = 0.65f) else Color(0xFFCCFBF1))
    score >= 40 -> (if (isDark) Color(0xFFFBBF24) else Color(0xFFB45309)) to
        (if (isDark) Color(0xFF78350F).copy(alpha = 0.48f) else Color(0xFFFEF3C7))
    else -> (if (isDark) Color(0xFFF87171) else Color(0xFFB91C1C)) to
        (if (isDark) Color(0xFF451A1A).copy(alpha = 0.55f) else Color(0xFFFEE2E2))
}

/**
 * Ultra-compact single-row horizontal `VG-MTF` strip (`~24.dp` height) displaying all 8 timeframes:
 * `1m | 5m | 10m | 15m | 30m | 1H | D | W`.
 * Designed to sit cleanly inside Portfolio holding cards above the existing Volume Gainer block
 * with zero extra recomposition overhead.
 */
@Composable
fun VgMtfStrip(
    ticker: String,
    snapshot: UnifiedVolumeGainerSnapshot?,
    modifier: Modifier = Modifier,
    selectedTimeframe: VgTimeframe? = null,
    onSelectTimeframe: ((VgTimeframe) -> Unit)? = null
) {
    val marketColors = LocalMarketColors.current
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f

    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .testTag("vg_mtf_strip_$ticker"),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "VG",
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 8.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 0.3.sp
            ),
            color = marketColors.subtleText,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(end = 1.dp)
        )
        VgTimeframe.entries.forEach { tf ->
            val score = snapshot?.scoreFor(tf)
            val (fg, bg) = vgMtfHeatmapColors(score, marketColors, isDark)
            val isSelected = selectedTimeframe == tf
            val pillMod = Modifier
                .height(23.dp)
                .clip(RoundedCornerShape(5.dp))
                .then(
                    if (onSelectTimeframe != null) {
                        Modifier.clickable { onSelectTimeframe(tf) }
                    } else {
                        Modifier
                    }
                )
                .testTag("vg_mtf_${ticker}_${tf.key.lowercase(Locale.US)}")
            Surface(
                shape = RoundedCornerShape(5.dp),
                color = bg,
                border = BorderStroke(
                    width = if (isSelected) 1.25.dp else 0.5.dp,
                    color = if (isSelected) MaterialTheme.colorScheme.primary else fg.copy(alpha = if (score != null) 0.32f else 0.16f)
                ),
                modifier = pillMod
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier.padding(horizontal = 4.5.dp)
                ) {
                    Text(
                        text = tf.shortLabel,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 8.sp,
                            lineHeight = 9.sp,
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = marketColors.subtleText,
                        maxLines = 1,
                        softWrap = false
                    )
                    Text(
                        text = UnifiedVolumeGainerEngine.formatScore(score),
                        style = TabularPriceStyle.copy(
                            fontSize = 8.5.sp,
                            lineHeight = 9.5.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        color = fg,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
    }
}

/**
 * Collapsible Stock Detail card displaying the centralized 8-timeframe `VG-MTF` grid and a compact
 * ratio + % breakdown table against Previous Day and Volume SMA 5 / 10 / 20 / 30 / 50 / 100 / 200.
 */
@Composable
fun VgMtfDetailCard(
    symbol: String,
    ticker: String,
    snapshot: UnifiedVolumeGainerSnapshot?,
    activeTimeframeLabel: String,
    initiallyExpanded: Boolean = true,
    isLoading: Boolean = false,
    onSelectTimeframe: ((VgTimeframe) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val marketColors = LocalMarketColors.current
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    var expanded by rememberSaveable("vg_mtf_detail_expanded_$symbol") {
        mutableStateOf(initiallyExpanded)
    }
    val context = LocalContext.current
    val store = remember(context) { FastLocalStateStore(context.applicationContext) }
    androidx.compose.runtime.LaunchedEffect(store) {
        UnifiedVolumeGainerEngine.attachPreferencesStore(store)
    }
    val selectedTf by UnifiedVolumeGainerEngine.globalTimeframe.collectAsStateWithLifecycle()
    val activeSnap = remember(snapshot, selectedTf) {
        snapshot?.forTimeframe(selectedTf)
    }
    val (badgeFg, badgeBg) = vgMtfHeatmapColors(activeSnap?.takeIf { it.hasData }?.score, marketColors, isDark)
    val timeFormatter = remember { SimpleDateFormat("HH:mm", Locale.US) }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, marketColors.cardBorder),
        modifier = modifier
            .fillMaxWidth()
            .testTag("vg_mtf_detail_card")
    ) {
        Column(modifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { expanded = !expanded }
                    .padding(vertical = 2.dp)
                    .testTag("vg_mtf_detail_toggle"),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ShowChart,
                        contentDescription = null,
                        tint = if (isDark) Color(0xFF2DD4BF) else Color(0xFF0F766E),
                        modifier = Modifier.size(16.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Volume Gainer (VG-MTF)",
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val dirLabel = when (activeSnap?.priceDirection) {
                            "BULLISH" -> " • Bullish Vol"
                            "MILD_BULLISH" -> " • Mild"
                            "BEARISH" -> " • Bearish Vol"
                            else -> ""
                        }
                        val rawNote = if (activeSnap?.rawScore != null && activeSnap.rawScore != activeSnap.score) {
                            " (Raw ${activeSnap.rawScore})"
                        } else ""
                        val alignNote = when {
                            (activeSnap == null || !activeSnap.hasData) && isLoading -> "Loading ${selectedTf.label} candle volume…"
                            activeSnap == null || !activeSnap.hasData -> "Waiting for cached ${selectedTf.label} candles"
                            selectedTf.isIntraday -> "Current ${selectedTf.label} candle vs prev & SMA$dirLabel$rawNote"
                            selectedTf == VgTimeframe.W1 -> "Current week vs prev week & SMA$dirLabel$rawNote"
                            else -> "Current day vs prev day & SMA$dirLabel$rawNote"
                        }
                        Text(
                            text = alignNote,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                            color = if (activeSnap?.priceDirection == "BEARISH") marketColors.loss else marketColors.subtleText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = badgeBg,
                        border = BorderStroke(0.6.dp, badgeFg.copy(alpha = 0.35f))
                    ) {
                        val badgeSuffix = when (activeSnap?.priceDirection) {
                            "BEARISH" -> " • Dist"
                            "BULLISH" -> " • Bull"
                            else -> ""
                        }
                        Text(
                            text = if (activeSnap != null && activeSnap.hasData) {
                                "${selectedTf.shortLabel} ${activeSnap.score}/100$badgeSuffix"
                            } else {
                                "${selectedTf.shortLabel} —"
                            },
                            style = TabularPriceStyle.copy(fontSize = 9.5.sp, fontWeight = FontWeight.Bold),
                            color = badgeFg,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    Icon(
                        imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = if (expanded) "Collapse VG-MTF" else "Expand VG-MTF",
                        tint = marketColors.subtleText,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 7.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    // 8-timeframe interactive selector grid (4 x 2)
                    VgTimeframe.entries.chunked(4).forEach { rowTfs ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            rowTfs.forEach { tf ->
                                val tfSnap = snapshot?.forTimeframe(tf)
                                val sc = tfSnap?.takeIf { it.hasData }?.score
                                val (fg, bg) = vgMtfHeatmapColors(sc, marketColors, isDark)
                                val isSelected = tf == selectedTf
                                Surface(
                                    shape = RoundedCornerShape(7.dp),
                                    color = bg,
                                    border = BorderStroke(
                                        width = if (isSelected) 1.35.dp else 0.6.dp,
                                        color = if (isSelected) MaterialTheme.colorScheme.primary else fg.copy(alpha = if (sc != null) 0.30f else 0.16f)
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(7.dp))
                                        .clickable {
                                            UnifiedVolumeGainerEngine.setGlobalTimeframe(tf, store)
                                            onSelectTimeframe?.invoke(tf)
                                        }
                                        .testTag("vg_detail_grid_${tf.key.lowercase(Locale.US)}")
                                ) {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)
                                    ) {
                                        Text(
                                            text = tf.label,
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontSize = 9.sp,
                                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                            ),
                                            color = if (isSelected) MaterialTheme.colorScheme.primary else marketColors.subtleText,
                                            maxLines = 1
                                        )
                                        Text(
                                            text = if (sc != null) "$sc ${tfSnap?.volumeBand?.label?.take(1).orEmpty()}" else "—",
                                            style = TabularPriceStyle.copy(
                                                fontSize = 10.5.sp,
                                                fontWeight = FontWeight.Bold
                                            ),
                                            color = fg,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Breakdown table: Previous Day & SMA 5/10/20/30/50/100/200
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f),
                        border = BorderStroke(0.6.dp, marketColors.cardBorder.copy(alpha = 0.7f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                                    .padding(horizontal = 8.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Benchmark (${selectedTf.shortLabel})",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                                    color = marketColors.subtleText,
                                    modifier = Modifier.weight(1.25f)
                                )
                                Text(
                                    text = "Avg Vol",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                                    color = marketColors.subtleText,
                                    textAlign = TextAlign.End,
                                    modifier = Modifier.weight(0.95f)
                                )
                                Text(
                                    text = "Ratio",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                                    color = marketColors.subtleText,
                                    textAlign = TextAlign.End,
                                    modifier = Modifier.weight(0.75f)
                                )
                                Text(
                                    text = "vs Avg %",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                                    color = marketColors.subtleText,
                                    textAlign = TextAlign.End,
                                    modifier = Modifier.weight(0.95f)
                                )
                            }

                            val prevLabel = when (selectedTf) {
                                VgTimeframe.D1 -> "Previous Day"
                                VgTimeframe.W1 -> "Previous Week"
                                else -> "Previous Candle"
                            }
                            val metrics = listOf(
                                VolumeGainerMetric.PREV to prevLabel,
                                VolumeGainerMetric.SMA_5 to "SMA 5",
                                VolumeGainerMetric.SMA_10 to "SMA 10",
                                VolumeGainerMetric.SMA_20 to "SMA 20",
                                VolumeGainerMetric.SMA_30 to "SMA 30",
                                VolumeGainerMetric.SMA_50 to "SMA 50",
                                VolumeGainerMetric.SMA_100 to "SMA 100",
                                VolumeGainerMetric.SMA_200 to "SMA 200"
                            )
                            metrics.forEachIndexed { idx, (metric, rowLabel) ->
                                if (idx > 0) {
                                    HorizontalDivider(thickness = 0.5.dp, color = marketColors.cardBorder.copy(alpha = 0.45f))
                                }
                                val bench = activeSnap?.benchmarkFor(metric)?.takeIf { it.isFinite() && it > 0.0 }
                                val ratio = activeSnap?.ratioFor(metric)?.takeIf { it.isFinite() }
                                val pct = activeSnap?.changePercentFor(metric)?.takeIf { it.isFinite() }
                                val ratioColor = when {
                                    ratio == null -> marketColors.subtleText
                                    ratio >= 2.0 -> marketColors.strongGain
                                    ratio >= 1.2 -> marketColors.gain
                                    ratio < 0.85 -> marketColors.loss
                                    else -> MaterialTheme.colorScheme.onSurface
                                }
                                val pctColor = when {
                                    pct == null -> marketColors.subtleText
                                    pct > 0.0 -> marketColors.gain
                                    pct < 0.0 -> marketColors.loss
                                    else -> marketColors.subtleText
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 8.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = rowLabel,
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Medium),
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.weight(1.25f)
                                    )
                                    Text(
                                        text = bench?.let { Formatters.formatVolume(it.toLong()) } ?: "—",
                                        style = TabularPriceStyle.copy(fontSize = 10.sp),
                                        color = marketColors.subtleText,
                                        textAlign = TextAlign.End,
                                        modifier = Modifier.weight(0.95f)
                                    )
                                    Text(
                                        text = UnifiedVolumeGainerEngine.formatRatio(ratio),
                                        style = TabularPriceStyle.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Bold),
                                        color = ratioColor,
                                        textAlign = TextAlign.End,
                                        modifier = Modifier.weight(0.75f)
                                    )
                                    Text(
                                        text = VolumeGainerEngine.formatCompactPercent(pct),
                                        style = TabularPriceStyle.copy(fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold),
                                        color = pctColor,
                                        textAlign = TextAlign.End,
                                        modifier = Modifier.weight(0.95f)
                                    )
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val curVolText = activeSnap?.currentVolume?.takeIf { it > 0L }?.let {
                            "Cur Vol: ${Formatters.formatVolume(it)}"
                        } ?: "Cur Vol: —"
                        Text(
                            text = curVolText,
                            style = TabularPriceStyle.copy(fontSize = 9.5.sp, fontWeight = FontWeight.Medium),
                            color = marketColors.subtleText
                        )
                        val tsText = when {
                            activeSnap?.updatedAtMillis != null && activeSnap.updatedAtMillis > 0L ->
                                "Updated ${timeFormatter.format(Date(activeSnap.updatedAtMillis))} • ${activeSnap.completedBarsCount} bars"
                            isLoading -> "$ticker • Loading ${selectedTf.shortLabel} data…"
                            else -> "$ticker • No cached ${selectedTf.shortLabel} data"
                        }
                        Text(
                            text = tsText,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                            color = marketColors.subtleText
                        )
                    }
                }
            }
        }
    }
}
