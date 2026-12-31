package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.repository.AnalystRatingCode
import com.example.data.repository.AnalystRatingSnapshot
import com.example.ui.theme.LocalMarketColors
import com.example.ui.theme.MarketColors
import com.example.ui.theme.TabularPriceStyle
import java.util.Locale

internal fun analystRatingColors(
    code: AnalystRatingCode?,
    isFresh: Boolean,
    isEstimated: Boolean,
    isDark: Boolean,
    marketColors: MarketColors
): Pair<Color, Color> {
    if (code == null || !isFresh) {
        return marketColors.subtleText to Color.Transparent
    }
    val estAlphaMul = if (isEstimated) 0.55f else 1.0f
    return when (code) {
        AnalystRatingCode.STRONG_BUY -> {
            val fg = if (isDark) Color(0xFF10B981) else Color(0xFF047857)
            fg.copy(alpha = if (isEstimated) 0.72f else 1f) to fg.copy(alpha = (if (isDark) 0.22f else 0.16f) * estAlphaMul)
        }
        AnalystRatingCode.BUY -> {
            val fg = marketColors.gain
            fg.copy(alpha = if (isEstimated) 0.72f else 1f) to fg.copy(alpha = 0.13f * estAlphaMul)
        }
        AnalystRatingCode.HOLD -> {
            val fg = marketColors.signalAmber
            fg.copy(alpha = if (isEstimated) 0.72f else 1f) to fg.copy(alpha = 0.15f * estAlphaMul)
        }
        AnalystRatingCode.SELL -> {
            val fg = marketColors.loss
            fg.copy(alpha = if (isEstimated) 0.72f else 1f) to fg.copy(alpha = 0.14f * estAlphaMul)
        }
        AnalystRatingCode.STRONG_SELL -> {
            val fg = if (isDark) Color(0xFFEF4444) else Color(0xFFB91C1C)
            fg.copy(alpha = if (isEstimated) 0.72f else 1f) to fg.copy(alpha = (if (isDark) 0.24f else 0.18f) * estAlphaMul)
        }
    }
}

/**
 * Compact color-coded `AR` (Analyst Rating) cell shared by every Table View (`TradingViewCompactTable`
 * and `PeerComparisonCard`). Supports:
 * - Verified live consensus (`SB`/`B`/`H`/`S`/`SS`) with target price upside/downside
 * - Muted Portfolio fallback (`eSB`/`eB`/`eH`/`eS`/`eSS`) clearly labeled *Estimated*
 * - 90-day freshness cutoff (`Stale` if older)
 * - Instant manual refresh on tap inside the tooltip popover
 */
@Composable
fun AnalystRatingBadgeCell(
    ticker: String,
    snapshot: AnalystRatingSnapshot?,
    modifier: Modifier = Modifier,
    livePrice: Double? = null,
    isRefreshing: Boolean = false,
    onRefreshRequested: (() -> Unit)? = null,
    nowMillis: Long = System.currentTimeMillis()
) {
    val marketColors = LocalMarketColors.current
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    var showTooltip by remember { mutableStateOf(false) }

    val isEstimated = snapshot?.isEstimated == true
    val isFresh = snapshot?.isFresh(nowMillis) == true
    val isStale = snapshot?.isStale(nowMillis) == true
    val (fg, bg) = analystRatingColors(snapshot?.ratingCode, isFresh, isEstimated, isDark, marketColors)
    val displayText = when {
        isFresh && snapshot != null && isEstimated -> snapshot.ratingCode.estimatedBadgeLabel
        isFresh && snapshot != null -> snapshot.ratingCode.badgeLabel
        isStale -> "Stale"
        else -> "—"
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .clip(RoundedCornerShape(5.dp))
            .clickable { showTooltip = true }
            .testTag("tv_table_ar_cell_${ticker.lowercase(Locale.US)}")
    ) {
        if (isRefreshing) {
            CircularProgressIndicator(
                strokeWidth = 1.5.dp,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(14.dp)
            )
        } else if (isFresh && snapshot != null) {
            Surface(
                shape = RoundedCornerShape(5.dp),
                color = bg,
                border = BorderStroke(
                    width = if (isEstimated) 0.55.dp else 0.7.dp,
                    color = fg.copy(alpha = if (isEstimated) 0.35f else 0.45f)
                )
            ) {
                Text(
                    text = displayText,
                    style = TabularPriceStyle.copy(
                        fontSize = 9.5.sp,
                        fontWeight = if (isEstimated) FontWeight.SemiBold else FontWeight.ExtraBold
                    ),
                    color = fg,
                    maxLines = 1,
                    softWrap = false,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                )
            }
        } else {
            Text(
                text = displayText,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = if (isStale) 9.sp else 11.sp,
                    fontWeight = FontWeight.Medium
                ),
                color = marketColors.subtleText.copy(alpha = if (isStale) 0.72f else 0.85f),
                maxLines = 1,
                softWrap = false,
                textAlign = TextAlign.Center
            )
        }

        DropdownMenu(
            expanded = showTooltip,
            onDismissRequest = { showTooltip = false },
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .width(252.dp)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "$ticker • Analyst Rating",
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (isFresh && snapshot != null) {
                        Surface(shape = RoundedCornerShape(4.dp), color = bg) {
                            Text(
                                text = if (isEstimated) "Est. ${snapshot.ratingCode.fullLabel}" else snapshot.ratingCode.fullLabel,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = fg,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.5.dp)
                            )
                        }
                    } else if (isStale) {
                        Surface(
                            shape = RoundedCornerShape(4.dp),
                            color = marketColors.signalAmber.copy(alpha = 0.16f)
                        ) {
                            Text(
                                text = "Stale >90d",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = marketColors.signalAmber,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.5.dp)
                            )
                        }
                    }
                }

                if (snapshot == null || !snapshot.hasValidData) {
                    Text(
                        text = "No external analyst coverage cached yet. Tap Refresh to query Yahoo Finance & TradingView live.",
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 10.5.sp, lineHeight = 14.sp),
                        color = marketColors.subtleText
                    )
                } else if (isEstimated) {
                    HorizontalDivider(thickness = 0.5.dp, color = marketColors.cardBorder.copy(alpha = 0.5f))
                    Text(
                        text = "Estimated from OSS + TS(1D) because no external analysts cover this Portfolio stock.",
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 10.sp, lineHeight = 14.sp),
                        color = marketColors.subtleText
                    )
                    Text(
                        text = "Source: ${snapshot.sourceName}",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                        color = marketColors.subtleText
                    )
                } else {
                    HorizontalDivider(thickness = 0.5.dp, color = marketColors.cardBorder.copy(alpha = 0.5f))
                    val buyTotal = snapshot.combinedBuyCount
                    val sellTotal = snapshot.combinedSellCount
                    val total = snapshot.totalAnalysts.coerceAtLeast(buyTotal + snapshot.holdCount + sellTotal)

                    if (total > 0) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Buy: $buyTotal",
                                style = TabularPriceStyle.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Bold),
                                color = marketColors.gain
                            )
                            Text(
                                text = "Hold: ${snapshot.holdCount}",
                                style = TabularPriceStyle.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Bold),
                                color = marketColors.signalAmber
                            )
                            Text(
                                text = "Sell: $sellTotal",
                                style = TabularPriceStyle.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Bold),
                                color = marketColors.loss
                            )
                        }
                        if (snapshot.strongBuyCount > 0 || snapshot.strongSellCount > 0) {
                            Text(
                                text = "Breakdown: SB ${snapshot.strongBuyCount} • B ${snapshot.buyCount} • H ${snapshot.holdCount} • S ${snapshot.sellCount} • SS ${snapshot.strongSellCount}",
                                style = TabularPriceStyle.copy(fontSize = 9.sp),
                                color = marketColors.subtleText
                            )
                        }
                    }

                    snapshot.targetMeanPrice?.takeIf { it.isFinite() && it > 0.0 }?.let { target ->
                        val upside = snapshot.upsidePctAgainst(livePrice)
                        val upsideText = upside?.let {
                            val sign = if (it >= 0.0) "+" else ""
                            " ($sign${String.format(Locale.US, "%.1f", it)}%)"
                        }.orEmpty()
                        val targetColor = when {
                            upside == null -> MaterialTheme.colorScheme.onSurface
                            upside >= 0.0 -> marketColors.gain
                            else -> marketColors.loss
                        }
                        Text(
                            text = "Target Mean: ₹${String.format(Locale.US, "%.2f", target)}$upsideText",
                            style = TabularPriceStyle.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Bold),
                            color = targetColor
                        )
                    }

                    snapshot.recommendationMean?.takeIf { it.isFinite() }?.let { mean ->
                        Text(
                            text = "Consensus Mean: ${String.format(Locale.US, "%.2f", mean)} / 5.0" +
                                (if (total > 0) " ($total analysts)" else ""),
                            style = TabularPriceStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.Medium),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Text(
                        text = "Source: ${snapshot.sourceName}",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                        color = marketColors.subtleText
                    )
                    Text(
                        text = "Updated: ${snapshot.formattedUpdatedDate()}" +
                            (if (isStale) " (older than 90-day cutoff)" else " (24h TTL • fresh ≤90d)"),
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                        color = if (isStale) marketColors.signalAmber else marketColors.gain
                    )
                }

                if (onRefreshRequested != null) {
                    HorizontalDivider(thickness = 0.5.dp, color = marketColors.cardBorder.copy(alpha = 0.4f))
                    TextButton(
                        onClick = {
                            showTooltip = false
                            onRefreshRequested()
                        },
                        enabled = !isRefreshing,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("ar_refresh_button_${ticker.lowercase(Locale.US)}")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (isRefreshing) "Refreshing…" else "Refresh Live AR",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
    }
}
