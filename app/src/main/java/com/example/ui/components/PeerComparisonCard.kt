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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CompareArrows
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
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
import com.example.domain.model.PeerComparisonRow
import com.example.ui.theme.LocalMarketColors
import com.example.ui.theme.MarketColors
import com.example.ui.theme.TabularPriceStyle
import java.util.Locale

@Composable
fun PeerComparisonCard(
    sector: String?,
    peers: List<PeerComparisonRow>,
    isLoading: Boolean,
    symbol: String,
    onSelectPeer: (String) -> Unit = {},
    initiallyExpanded: Boolean = true,
    modifier: Modifier = Modifier
) {
    val marketColors = LocalMarketColors.current
    var expanded by rememberSaveable("peer_comparison_expanded_$symbol") {
        mutableStateOf(initiallyExpanded)
    }
    val competitorCount = peers.count { !it.isCurrentStock }
    val cleanSector = sector?.trim()?.takeIf { it.isNotBlank() && !it.equals("Unknown", ignoreCase = true) }

    val maxTs = peers.maxOfOrNull { it.technicalScore }
    val maxFs = peers.maxOfOrNull { it.fundamentalScore }
    val maxRs = peers.mapNotNull { it.returnScore }.maxOrNull()
    val maxF = peers.mapNotNull { it.fPercent }.maxOrNull()
    val maxSs = peers.mapNotNull { it.shareholdingScore }.maxOrNull()
    val maxMs = peers.mapNotNull { it.marginScore }.maxOrNull()
    val maxMas = peers.mapNotNull { it.masScore }.maxOrNull()
    val maxTot = peers.mapNotNull { it.totalScore }.maxOrNull()
    val horizontalScrollState = rememberScrollState()

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, marketColors.cardBorder),
        modifier = modifier
            .fillMaxWidth()
            .testTag("peer_comparison_card")
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { expanded = !expanded }
                    .padding(vertical = 1.dp)
                    .testTag("peer_comparison_expand_toggle"),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CompareArrows,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Peer Comparison",
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val subtitle = when {
                            isLoading && peers.isEmpty() -> "Loading sector peers..."
                            competitorCount > 0 && cleanSector != null ->
                                "Ranked by TOT (TS, FS, RS, F%, SS, MS, MAS) • $competitorCount $cleanSector peers"
                            competitorCount > 0 ->
                                "Ranked by TOT (TS, FS, RS, F%, SS, MS, MAS) • $competitorCount peers"
                            cleanSector != null -> "$cleanSector Sector"
                            else -> "Sector peers"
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
                    if (isLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(13.dp),
                            strokeWidth = 2.dp
                        )
                    }
                    if (cleanSector != null) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
                        ) {
                            Text(
                                text = cleanSector,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 9.5.sp,
                                    fontWeight = FontWeight.SemiBold
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Icon(
                        imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = if (expanded) "Collapse Peer Comparison" else "Expand Peer Comparison",
                        tint = marketColors.subtleText,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp)
                        .testTag("peer_comparison_table")
                ) {
                    if (peers.isEmpty() && !isLoading) {
                        Text(
                            text = "No same-sector competitors available in the live market universe.",
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                            color = marketColors.subtleText,
                            modifier = Modifier.padding(vertical = 4.dp)
                        )
                    } else if (peers.isNotEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(9.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.22f),
                            border = BorderStroke(0.6.dp, marketColors.cardBorder.copy(alpha = 0.7f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                // Pinned Stock column + horizontally scrollable TS | FS | RS | F% | SS | MS | MAS | TOT
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                                        .padding(vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Stock",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold
                                        ),
                                        color = marketColors.subtleText,
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = Modifier
                                            .width(112.dp)
                                            .padding(start = 8.dp, end = 6.dp)
                                    )
                                    Box(
                                        modifier = Modifier
                                            .width(0.75.dp)
                                            .height(16.dp)
                                            .background(marketColors.cardBorder.copy(alpha = 0.6f))
                                    )
                                    Row(
                                        modifier = Modifier
                                            .weight(1f)
                                            .horizontalScroll(horizontalScrollState)
                                            .padding(horizontal = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        PeerHeaderCol("TS", Modifier.width(52.dp))
                                        PeerHeaderCol("FS", Modifier.width(52.dp))
                                        PeerHeaderCol("RS", Modifier.width(52.dp))
                                        PeerHeaderCol("F%", Modifier.width(68.dp))
                                        PeerHeaderCol("SS", Modifier.width(52.dp))
                                        PeerHeaderCol("MS", Modifier.width(52.dp))
                                        PeerHeaderCol("MAS", Modifier.width(52.dp))
                                        PeerHeaderCol("TOT", Modifier.width(54.dp))
                                    }
                                }

                                peers.forEachIndexed { index, row ->
                                    if (index > 0) {
                                        HorizontalDivider(
                                            thickness = 0.5.dp,
                                            color = marketColors.cardBorder.copy(alpha = 0.5f)
                                        )
                                    }
                                    val rowBg = if (row.isCurrentStock) {
                                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.30f)
                                    } else {
                                        Color.Transparent
                                    }
                                    val rowModifier = if (!row.isCurrentStock) {
                                        Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .background(rowBg)
                                            .clickable { onSelectPeer(row.symbol) }
                                            .testTag("peer_row_${row.ticker.lowercase(Locale.US)}")
                                    } else {
                                        Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .background(rowBg)
                                            .testTag("peer_row_current")
                                    }

                                    Row(
                                        modifier = rowModifier,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        // Pinned Stock column + compact inline horizontal "Current" pill
                                        Column(
                                            modifier = Modifier
                                                .width(112.dp)
                                                .padding(start = 8.dp, end = 6.dp, top = 5.dp, bottom = 5.dp)
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Text(
                                                    text = row.ticker,
                                                    style = MaterialTheme.typography.labelMedium.copy(
                                                        fontSize = 11.5.sp,
                                                        fontWeight = FontWeight.Bold
                                                    ),
                                                    color = if (row.isCurrentStock) {
                                                        MaterialTheme.colorScheme.primary
                                                    } else {
                                                        MaterialTheme.colorScheme.onSurface
                                                    },
                                                    maxLines = 1,
                                                    softWrap = false,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f, fill = false)
                                                )
                                                if (row.isCurrentStock) {
                                                    Surface(
                                                        shape = RoundedCornerShape(4.dp),
                                                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                                                    ) {
                                                        Text(
                                                            text = "Current",
                                                            style = MaterialTheme.typography.labelSmall.copy(
                                                                fontSize = 7.5.sp,
                                                                fontWeight = FontWeight.Bold,
                                                                lineHeight = 9.sp
                                                            ),
                                                            color = MaterialTheme.colorScheme.primary,
                                                            maxLines = 1,
                                                            softWrap = false,
                                                            modifier = Modifier.padding(horizontal = 3.5.dp, vertical = 1.dp)
                                                        )
                                                    }
                                                }
                                            }
                                            Text(
                                                text = row.companyName,
                                                style = MaterialTheme.typography.labelSmall.copy(
                                                    fontSize = 9.sp,
                                                    lineHeight = 11.sp
                                                ),
                                                color = marketColors.subtleText,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }

                                        Box(
                                            modifier = Modifier
                                                .width(0.75.dp)
                                                .height(28.dp)
                                                .background(marketColors.cardBorder.copy(alpha = 0.6f))
                                        )

                                        Row(
                                            modifier = Modifier
                                                .weight(1f)
                                                .horizontalScroll(horizontalScrollState)
                                                .padding(horizontal = 4.dp, vertical = 5.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            PeerScoreBadgeCell(
                                                score = row.technicalScore,
                                                isLeader = maxTs != null && row.technicalScore == maxTs && row.technicalScore >= 55,
                                                isLoading = false,
                                                marketColors = marketColors,
                                                modifier = Modifier.width(52.dp)
                                            )
                                            PeerScoreBadgeCell(
                                                score = row.fundamentalScore,
                                                isLeader = maxFs != null && row.fundamentalScore == maxFs && row.fundamentalScore >= 55,
                                                isLoading = false,
                                                marketColors = marketColors,
                                                modifier = Modifier.width(52.dp)
                                            )
                                            PeerScoreBadgeCell(
                                                score = row.returnScore,
                                                isLeader = maxRs != null && row.returnScore == maxRs && row.returnScore >= 55,
                                                isLoading = false,
                                                marketColors = marketColors,
                                                modifier = Modifier.width(52.dp)
                                            )
                                            PeerFPercentBadgeCell(
                                                fPercent = row.fPercent,
                                                isLeader = maxF != null && row.fPercent != null && row.fPercent == maxF && row.fPercent > 0.0,
                                                isLoading = isLoading,
                                                marketColors = marketColors,
                                                modifier = Modifier.width(68.dp)
                                            )
                                            PeerScoreBadgeCell(
                                                score = row.shareholdingScore,
                                                isLeader = maxSs != null && row.shareholdingScore == maxSs && row.shareholdingScore >= 55,
                                                isLoading = isLoading,
                                                marketColors = marketColors,
                                                modifier = Modifier.width(52.dp)
                                            )
                                            PeerScoreBadgeCell(
                                                score = row.marginScore,
                                                isLeader = maxMs != null && row.marginScore == maxMs && row.marginScore >= 55,
                                                isLoading = isLoading,
                                                marketColors = marketColors,
                                                modifier = Modifier.width(52.dp)
                                            )
                                            PeerScoreBadgeCell(
                                                score = row.masScore,
                                                isLeader = maxMas != null && row.masScore == maxMas && row.masScore >= 55,
                                                isLoading = false,
                                                marketColors = marketColors,
                                                modifier = Modifier.width(52.dp)
                                            )
                                            PeerScoreBadgeCell(
                                                score = row.totalScore,
                                                isLeader = maxTot != null && row.totalScore == maxTot && row.totalScore >= 55,
                                                isLoading = false,
                                                marketColors = marketColors,
                                                modifier = Modifier.width(54.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Sorted high → low Total Score (TOT) • Swipe scores • Tap a peer to view its chart",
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
private fun PeerHeaderCol(
    label: String,
    modifier: Modifier = Modifier
) {
    val marketColors = LocalMarketColors.current
    Text(
        text = label,
        style = MaterialTheme.typography.labelSmall.copy(
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold
        ),
        color = marketColors.subtleText,
        textAlign = TextAlign.Center,
        maxLines = 1,
        softWrap = false,
        modifier = modifier
    )
}

@Composable
private fun PeerScoreBadgeCell(
    score: Int?,
    isLeader: Boolean,
    isLoading: Boolean,
    marketColors: MarketColors,
    modifier: Modifier = Modifier
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier.padding(horizontal = 2.dp)
    ) {
        if (score == null) {
            Text(
                text = if (isLoading) "…" else "—",
                style = TabularPriceStyle.copy(
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    fontFeatureSettings = "tnum"
                ),
                color = marketColors.subtleText,
                maxLines = 1,
                softWrap = false
            )
        } else {
            val (fg, bg) = when {
                score >= 65 -> marketColors.gain to marketColors.gainContainer
                score >= 45 -> marketColors.signalAmber to marketColors.signalAmberContainer
                else -> marketColors.loss to marketColors.lossContainer
            }
            Surface(
                shape = RoundedCornerShape(5.dp),
                color = bg,
                border = if (isLeader) BorderStroke(0.75.dp, fg.copy(alpha = 0.65f)) else null
            ) {
                Text(
                    text = score.toString(),
                    style = TabularPriceStyle.copy(
                        fontSize = 12.sp,
                        fontWeight = if (isLeader || score >= 65) FontWeight.ExtraBold else FontWeight.Bold,
                        fontFeatureSettings = "tnum"
                    ),
                    color = fg,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.5.dp)
                )
            }
        }
    }
}

@Composable
private fun PeerFPercentBadgeCell(
    fPercent: Double?,
    isLeader: Boolean,
    isLoading: Boolean,
    marketColors: MarketColors,
    modifier: Modifier = Modifier
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier.padding(horizontal = 2.dp)
    ) {
        if (fPercent == null || !fPercent.isFinite()) {
            Text(
                text = if (isLoading) "…" else "—",
                style = TabularPriceStyle.copy(
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    fontFeatureSettings = "tnum"
                ),
                color = marketColors.subtleText,
                maxLines = 1,
                softWrap = false
            )
        } else {
            val isPositive = fPercent >= 0.0
            val fg = if (isPositive) marketColors.gain else marketColors.loss
            val bg = if (isPositive) marketColors.gainContainer else marketColors.lossContainer
            val sign = if (isPositive) "+" else ""
            val formatted = String.format(Locale.US, "%s%.1f%%", sign, fPercent)
            Surface(
                shape = RoundedCornerShape(5.dp),
                color = bg,
                border = if (isLeader) BorderStroke(0.75.dp, fg.copy(alpha = 0.65f)) else null
            ) {
                Text(
                    text = formatted,
                    style = TabularPriceStyle.copy(
                        fontSize = 12.sp,
                        fontWeight = if (isLeader || isPositive) FontWeight.ExtraBold else FontWeight.Bold,
                        fontFeatureSettings = "tnum"
                    ),
                    color = fg,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.5.dp)
                )
            }
        }
    }
}
