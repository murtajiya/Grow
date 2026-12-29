package com.example.ui.components

import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.repository.QuoteHub
import com.example.data.repository.TechnicalScoreHub
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.indicator.FinancialAnalysisCalculator
import com.example.domain.model.IntradayStock
import com.example.domain.model.ReturnScoreRating
import com.example.domain.model.ReturnScoreSummary
import com.example.domain.model.ScoreRating
import com.example.domain.model.ShareholdingPdfMetric
import com.example.domain.model.ShareholdingScoreRating
import com.example.ui.theme.LocalMarketColors
import com.example.ui.theme.MarketColors
import com.example.ui.theme.TabularPriceStyle
import java.util.Locale

@Composable
fun IntradayStockCard(
    stock: IntradayStock,
    isPinned: Boolean,
    onClick: () -> Unit,
    onTogglePin: () -> Unit,
    modifier: Modifier = Modifier,
    badgeText: String? = null,
    subtitleMetaText: String? = null,
    onDelete: (() -> Unit)? = null,
    compact: Boolean = false
) {
    val marketColors = LocalMarketColors.current
    val liveQuotes by QuoteHub.sharedLiveQuotes.collectAsStateWithLifecycle()
    val liveSnap = QuoteHub.resolveLiveSnapshot(liveQuotes, stock.metadata.symbol)
    val liveStock = if (liveSnap != null) {
        stock.copy(
            lastPrice = if (liveSnap.ltp.isFinite() && liveSnap.ltp > 0.0) liveSnap.ltp else stock.lastPrice,
            changePercent = if (liveSnap.changePct.isFinite()) liveSnap.changePct else stock.changePercent,
            volume = if (liveSnap.volume > 0L) liveSnap.volume else stock.volume,
            dayHigh = if (liveSnap.dayHigh > 0.0) liveSnap.dayHigh else stock.dayHigh,
            dayLow = if (liveSnap.dayLow > 0.0) liveSnap.dayLow else stock.dayLow,
            exchangeTimestampMillis = liveSnap.exchangeTimestampMillis.takeIf { it > 0L } ?: stock.exchangeTimestampMillis,
            lastUpdatedMillis = liveSnap.fetchedAtMillis.takeIf { it > 0L } ?: stock.lastUpdatedMillis,
            isFromCache = if (liveSnap.fetchedAtMillis > 0L) false else stock.isFromCache,
            volumeVsWeekAvgPercent = liveSnap.vgPct ?: stock.volumeVsWeekAvgPercent
        )
    } else {
        stock
    }
    val isPositive = liveStock.changePercent >= 0.0
    val deltaColor = if (isPositive) marketColors.gain else marketColors.loss
    val deltaBg = if (isPositive) marketColors.gainContainer else marketColors.lossContainer

    val signal = stock.technicals.primarySignal
    val (signalColor, signalBg) = when (signal.isBullish) {
        true -> marketColors.gain to marketColors.gainContainer
        false -> marketColors.loss to marketColors.lossContainer
        null -> marketColors.signalAmber to marketColors.signalAmberContainer
    }

    val daySpan = (stock.dayHigh - stock.dayLow).coerceAtLeast(0.01)
    val dayProgress = ((stock.lastPrice - stock.dayLow) / daySpan).toFloat().coerceIn(0f, 1f)
    val cornerRadius = if (compact) 12.dp else 18.dp

    Surface(
        shape = RoundedCornerShape(cornerRadius),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, marketColors.cardBorder),
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(cornerRadius))
            .clickable(onClick = onClick)
            .testTag("stock_card_${stock.metadata.ticker}")
    ) {
        Column(
            modifier = Modifier.padding(
                horizontal = if (compact) 10.dp else 12.dp,
                vertical = if (compact) 5.dp else 10.dp
            )
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(if (compact) 26.dp else 34.dp)
                        .clip(RoundedCornerShape(if (compact) 7.dp else 10.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Text(
                        text = stock.metadata.ticker.take(2),
                        style = if (compact) {
                            MaterialTheme.typography.labelMedium
                        } else {
                            MaterialTheme.typography.labelLarge
                        },
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                Spacer(modifier = Modifier.width(if (compact) 6.dp else 8.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 5.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = stock.metadata.ticker,
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontSize = if (compact) 13.sp else 14.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Surface(
                            shape = RoundedCornerShape(4.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant
                        ) {
                            Text(
                                text = stock.metadata.exchange,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = if (compact) 9.sp else 10.sp
                                ),
                                color = marketColors.subtleText,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                            )
                        }
                        if (!badgeText.isNullOrBlank()) {
                            Surface(
                                shape = RoundedCornerShape(4.dp),
                                color = MaterialTheme.colorScheme.primaryContainer
                            ) {
                                Text(
                                    text = badgeText,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = if (compact) 9.sp else 10.sp
                                    ),
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                )
                            }
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "${stock.metadata.companyName} • ${stock.metadata.sector}",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = if (compact) 10.sp else 11.sp
                            ),
                            color = marketColors.subtleText,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (liveStock.lastUpdatedMillis > 0L) {
                            QuoteTimestampBadge(
                                lastUpdatedMillis = liveStock.lastUpdatedMillis,
                                isFromCache = liveStock.isFromCache,
                                exchangeTimestampMillis = liveStock.exchangeTimestampMillis
                            )
                        }
                    }
                    if (!subtitleMetaText.isNullOrBlank()) {
                        Text(
                            text = subtitleMetaText,
                            style = TabularPriceStyle.copy(
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.Medium
                            ),
                            color = marketColors.subtleText,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("card_meta_${stock.metadata.ticker}")
                        )
                    }
                }

                Spacer(modifier = Modifier.width(if (compact) 4.dp else 6.dp))

                Surface(
                    shape = RoundedCornerShape(if (compact) 5.dp else 6.dp),
                    color = deltaBg
                ) {
                    Text(
                        text = if (compact) {
                            "₹${Formatters.formatNumber(liveStock.lastPrice, 1)}"
                        } else {
                            Formatters.formatSignedPercent(liveStock.changePercent)
                        },
                        style = TabularPriceStyle.copy(
                            fontSize = if (compact) 10.5.sp else 11.sp,
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = if (compact) MaterialTheme.colorScheme.onSurface else deltaColor,
                        modifier = Modifier.padding(
                            horizontal = if (compact) 5.dp else 6.dp,
                            vertical = if (compact) 2.dp else 3.dp
                        ),
                        maxLines = 1,
                        softWrap = false
                    )
                }

                if (onDelete != null) {
                    IconButton(
                        onClick = onDelete,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("delete_button_${stock.metadata.ticker}")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = "Remove ${stock.metadata.ticker}",
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(if (compact) 18.dp else 20.dp)
                        )
                    }
                } else {
                    IconButton(
                        onClick = onTogglePin,
                        modifier = if (compact) {
                            Modifier
                                .size(28.dp)
                                .testTag("pin_button_${stock.metadata.ticker}")
                        } else {
                            Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("pin_button_${stock.metadata.ticker}")
                        }
                    ) {
                        Icon(
                            imageVector = if (isPinned) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                            contentDescription = if (isPinned) "Remove ${stock.metadata.ticker} from watchlist" else "Add ${stock.metadata.ticker} to watchlist",
                            tint = if (isPinned) MaterialTheme.colorScheme.primary else marketColors.subtleText,
                            modifier = Modifier.size(if (compact) 16.dp else 20.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(if (compact) 4.dp else 6.dp))
            HorizontalDivider(
                thickness = if (compact) 0.5.dp else 1.dp,
                color = marketColors.cardBorder.copy(alpha = 0.5f)
            )
            Spacer(modifier = Modifier.height(if (compact) 4.dp else 6.dp))

            // Screener Attribute Grid: Row 1 (%Chg | Vol1W | 52H | 52L), Row 2 (TS | FS | RS | F% | MAS)
            val hubScores by TechnicalScoreHub.scores.collectAsStateWithLifecycle()
            val unifiedScores by com.example.domain.indicator.UnifiedScoreEngine.scores.collectAsStateWithLifecycle()
            val uScores = com.example.domain.indicator.UnifiedScoreEngine.resolve(unifiedScores, stock.metadata.symbol)
            val hubTs = TechnicalScoreHub.resolve(hubScores, stock.metadata.symbol, "15m")
                ?: TechnicalScoreHub.resolve(hubScores, stock.metadata.symbol, "1D")
            val effectiveTsScore = liveSnap?.tsScore ?: hubTs?.score ?: uScores?.tsScore ?: liveStock.technicals.technicalScore
            val effectiveTsRating = liveSnap?.tsRating ?: hubTs?.scoreRating ?: uScores?.tsRating ?: liveStock.technicals.technicalRating
            val effectiveFsScore = uScores?.fsScore ?: stock.fundamentalSummary.fundamentalScore
            val effectiveFsRating = uScores?.fsRating ?: stock.fundamentalSummary.fundamentalRating
            val effectiveMas = uScores?.masScore
            val masColor = effectiveMas?.let {
                when {
                    it >= 70 -> marketColors.strongGain
                    it >= 45 -> marketColors.gain
                    it >= 25 -> marketColors.subtleText
                    else -> marketColors.loss
                }
            } ?: marketColors.subtleText
            val masBg = effectiveMas?.let { masColor.copy(alpha = 0.14f) }
                ?: MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
            val volWeekColor = if (stock.volumeVsWeekAvgPercent >= 0) marketColors.gain else marketColors.loss
            val (tsColor, tsBg) = scoreColors(effectiveTsRating, marketColors)
            val (fsColor, fsBg) = scoreColors(effectiveFsRating, marketColors)
            val rs = uScores?.rsSummary ?: stock.returnSummary
            val effectiveTotal = uScores?.totalScore ?: com.example.domain.indicator.UnifiedScoreEngine.computeTotalScore(
                fsScore = effectiveFsScore,
                rsScore = rs.takeIf { it.hasAnyMultiPeriodData }?.returnScore,
                ssScore = uScores?.ssScore,
                msScore = uScores?.msScore,
                masScore = effectiveMas
            )
            val totalColor = effectiveTotal?.let {
                when {
                    it >= 70 -> marketColors.strongGain
                    it >= 45 -> marketColors.gain
                    it >= 25 -> marketColors.subtleText
                    else -> marketColors.loss
                }
            } ?: marketColors.subtleText
            val totalBg = effectiveTotal?.let { totalColor.copy(alpha = 0.14f) }
                ?: MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
            val (rsColor, rsBg) = returnScoreColors(
                rating = rs.rating,
                hasData = rs.hasAnyMultiPeriodData,
                marketColors = marketColors,
                neutralBg = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
            )
            val effectiveFPctQoq = uScores?.ssSummary?.pdfQoqPct?.takeIf { it.isFinite() }
            val (pdfColor, pdfBg) = shareholdingFPctColors(
                qoqPct = effectiveFPctQoq,
                marketColors = marketColors,
                neutralBg = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
            )

            if (compact) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CompactMetricPair(
                        label = "%",
                        value = formatCompactCardSignedPercent(stock.changePercent),
                        valueColor = deltaColor,
                        modifier = Modifier.weight(0.95f)
                    )
                    CompactMetricPair(
                        label = "Vol",
                        value = formatCompactCardSignedPercent(stock.volumeVsWeekAvgPercent, wholeIfLarge = true),
                        valueColor = volWeekColor,
                        modifier = Modifier.weight(1.22f)
                    )
                    CompactMetricPair(
                        label = "52H",
                        value = String.format(Locale.US, "%.1f%%", stock.downFrom52WHighPercent),
                        valueColor = if (stock.downFrom52WHighPercent >= -5.0) marketColors.gain else marketColors.loss,
                        modifier = Modifier.weight(0.91f)
                    )
                    CompactMetricPair(
                        label = "52L",
                        value = formatCompactCardUnsignedPercent(stock.upFrom52WLowPercent),
                        valueColor = marketColors.gain,
                        modifier = Modifier.weight(0.92f)
                    )
                }

                Spacer(modifier = Modifier.height(2.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CompactScorePair(
                        label = "TS",
                        score = effectiveTsScore,
                        rating = effectiveTsRating,
                        textColor = tsColor,
                        bgColor = tsBg,
                        modifier = Modifier.weight(0.96f)
                    )
                    CompactScorePair(
                        label = "FS",
                        score = effectiveFsScore,
                        rating = effectiveFsRating,
                        textColor = fsColor,
                        bgColor = fsBg,
                        modifier = Modifier.weight(0.96f)
                    )
                    CompactReturnScorePair(
                        summary = rs,
                        textColor = rsColor,
                        bgColor = rsBg,
                        modifier = Modifier
                            .weight(0.88f)
                            .testTag("screener_rs_${stock.metadata.ticker}")
                    )
                    CompactPdfPair(
                        value = formatCompactShareholdingFPctValue(effectiveFPctQoq),
                        textColor = pdfColor,
                        bgColor = pdfBg,
                        modifier = Modifier
                            .weight(1.06f)
                            .testTag("screener_f_pct_${stock.metadata.ticker}")
                    )
                    CompactPdfPair(
                        value = effectiveMas?.toString() ?: "—",
                        textColor = masColor,
                        bgColor = masBg,
                        label = "MAS",
                        modifier = Modifier
                            .weight(0.77f)
                            .testTag("screener_mas_${stock.metadata.ticker}")
                    )
                    Row(
                        modifier = Modifier
                            .weight(0.77f)
                            .testTag("screener_total_${stock.metadata.ticker}"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(1.5.dp)
                    ) {
                        Text(
                            text = "TOT",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp),
                            color = marketColors.subtleText,
                            maxLines = 1,
                            softWrap = false
                        )
                        AnimatedScoreBadgeSurface(
                            valueKey = effectiveTotal,
                            targetContainerColor = totalBg,
                            shape = RoundedCornerShape(4.dp)
                        ) {
                            Text(
                                text = effectiveTotal?.toString() ?: "—",
                                style = TabularPriceStyle.copy(
                                    fontSize = 9.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFeatureSettings = "tnum"
                                ),
                                color = totalColor,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 2.5.dp, vertical = 1.dp)
                            )
                        }
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    MetricColumn(
                        label = "% Chg",
                        value = Formatters.formatSignedPercent(stock.changePercent),
                        valueColor = deltaColor,
                        modifier = Modifier.weight(0.95f)
                    )
                    MetricColumn(
                        label = "Vol 1W",
                        value = formatCompactCardSignedPercent(stock.volumeVsWeekAvgPercent, wholeIfLarge = true),
                        valueColor = volWeekColor,
                        modifier = Modifier.weight(1.15f)
                    )
                    MetricColumn(
                        label = "52W High",
                        value = String.format(Locale.US, "%.1f%%", stock.downFrom52WHighPercent),
                        valueColor = if (stock.downFrom52WHighPercent >= -5.0) marketColors.gain else marketColors.loss,
                        modifier = Modifier.weight(0.95f)
                    )
                    MetricColumn(
                        label = "52W Low",
                        value = formatCompactCardUnsignedPercent(stock.upFrom52WLowPercent),
                        valueColor = marketColors.gain,
                        modifier = Modifier.weight(0.95f)
                    )
                }

                Spacer(modifier = Modifier.height(4.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ScoreBadgeColumn(
                        label = "TS",
                        score = effectiveTsScore,
                        rating = effectiveTsRating,
                        textColor = tsColor,
                        bgColor = tsBg,
                        modifier = Modifier.weight(1f)
                    )
                    ScoreBadgeColumn(
                        label = "FS",
                        score = effectiveFsScore,
                        rating = effectiveFsRating,
                        textColor = fsColor,
                        bgColor = fsBg,
                        modifier = Modifier.weight(1f)
                    )
                    ReturnScoreBadgeColumn(
                        summary = rs,
                        textColor = rsColor,
                        bgColor = rsBg,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("screener_rs_${stock.metadata.ticker}")
                    )
                    PdfBadgeColumn(
                        value = formatShareholdingFPctValue(effectiveFPctQoq),
                        textColor = pdfColor,
                        bgColor = pdfBg,
                        modifier = Modifier
                            .weight(1.0f)
                            .testTag("screener_f_pct_${stock.metadata.ticker}")
                    )
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .weight(0.80f)
                            .testTag("screener_mas_${stock.metadata.ticker}")
                    ) {
                        Text(
                            text = "MAS",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                            color = marketColors.subtleText,
                            maxLines = 1
                        )
                        Surface(
                            shape = RoundedCornerShape(4.dp),
                            color = masBg
                        ) {
                            Text(
                                text = effectiveMas?.toString() ?: "—",
                                style = TabularPriceStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                                color = masColor,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                            )
                        }
                    }
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .weight(0.80f)
                            .testTag("screener_total_${stock.metadata.ticker}")
                    ) {
                        Text(
                            text = "TOT",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                            color = marketColors.subtleText,
                            maxLines = 1
                        )
                        AnimatedScoreBadgeSurface(
                            valueKey = effectiveTotal,
                            targetContainerColor = totalBg,
                            shape = RoundedCornerShape(4.dp)
                        ) {
                            Text(
                                text = effectiveTotal?.toString() ?: "—",
                                style = TabularPriceStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                                color = totalColor,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(if (compact) 3.dp else 6.dp))

            // Signal + Day Range micro-bar
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Surface(
                    shape = RoundedCornerShape(if (compact) 4.dp else 6.dp),
                    color = signalBg
                ) {
                    Text(
                        text = signal.label,
                        style = if (compact) {
                            MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp)
                        } else {
                            MaterialTheme.typography.labelMedium
                        },
                        color = signalColor,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(
                            horizontal = if (compact) 5.dp else 7.dp,
                            vertical = if (compact) 1.dp else 2.dp
                        )
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "L ${Formatters.formatNumber(stock.dayLow, 0)}",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = if (compact) 9.5.sp else 11.sp
                        ),
                        color = marketColors.subtleText
                    )
                    Box(
                        modifier = Modifier
                            .width(32.dp)
                            .height(if (compact) 3.dp else 4.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(dayProgress.coerceAtLeast(0.08f))
                                .height(if (compact) 3.dp else 4.dp)
                                .clip(CircleShape)
                                .background(deltaColor)
                        )
                    }
                    Text(
                        text = "H ${Formatters.formatNumber(stock.dayHigh, 0)}",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = if (compact) 9.5.sp else 11.sp
                        ),
                        color = marketColors.subtleText
                    )
                }
            }
        }
    }
}

@Composable
private fun CompactMetricPair(
    label: String,
    value: String,
    valueColor: Color,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
            color = LocalMarketColors.current.subtleText,
            maxLines = 1,
            softWrap = false
        )
        Text(
            text = value,
            style = TabularPriceStyle.copy(
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                fontFeatureSettings = "tnum"
            ),
            color = valueColor,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Clip
        )
    }
}

@Composable
private fun CompactScorePair(
    label: String,
    score: Int,
    rating: ScoreRating,
    textColor: Color,
    bgColor: Color,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
            color = LocalMarketColors.current.subtleText,
            maxLines = 1,
            softWrap = false
        )
        AnimatedScoreBadgeSurface(
            valueKey = score,
            targetContainerColor = bgColor,
            shape = RoundedCornerShape(4.dp)
        ) {
            Text(
                text = "$score·${rating.shortCode}",
                style = TabularPriceStyle.copy(
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Bold,
                    fontFeatureSettings = "tnum"
                ),
                color = textColor,
                modifier = Modifier.padding(horizontal = 2.5.dp, vertical = 1.dp),
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun MetricColumn(
    label: String,
    value: String,
    valueColor: Color,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = LocalMarketColors.current.subtleText
        )
        Text(
            text = value,
            style = TabularPriceStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
            color = valueColor,
            maxLines = 1
        )
    }
}

@Composable
private fun ScoreBadgeColumn(
    label: String,
    score: Int,
    rating: ScoreRating,
    textColor: Color,
    bgColor: Color,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = LocalMarketColors.current.subtleText
        )
        Spacer(modifier = Modifier.height(1.dp))
        AnimatedScoreBadgeSurface(
            valueKey = score,
            targetContainerColor = bgColor,
            shape = RoundedCornerShape(5.dp)
        ) {
            Text(
                text = "$score · ${rating.shortCode}",
                style = TabularPriceStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold),
                color = textColor,
                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                maxLines = 1
            )
        }
    }
}

@Composable
private fun CompactPdfPair(
    value: String,
    textColor: Color,
    bgColor: Color,
    modifier: Modifier = Modifier,
    label: String = "F%"
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp),
            color = LocalMarketColors.current.subtleText,
            maxLines = 1,
            softWrap = false
        )
        Surface(
            shape = RoundedCornerShape(4.dp),
            color = bgColor
        ) {
            Text(
                text = value,
                style = TabularPriceStyle.copy(
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Bold,
                    fontFeatureSettings = "tnum"
                ),
                color = textColor,
                modifier = Modifier.padding(horizontal = 2.5.dp, vertical = 1.dp),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Clip
            )
        }
    }
}

@Composable
private fun PdfBadgeColumn(
    value: String,
    textColor: Color,
    bgColor: Color,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
        Text(
            text = "F%",
            style = MaterialTheme.typography.labelSmall,
            color = LocalMarketColors.current.subtleText,
            maxLines = 1
        )
        Spacer(modifier = Modifier.height(1.dp))
        Surface(
            shape = RoundedCornerShape(5.dp),
            color = bgColor
        ) {
            Text(
                text = value,
                style = TabularPriceStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold),
                color = textColor,
                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

fun formatShareholdingFPctValue(qoqPct: Double?): String {
    val qoq = qoqPct?.takeIf { it.isFinite() } ?: return "—"
    val sign = if (qoq >= 0.0) "+" else ""
    return String.format(Locale.US, "%s%.2f%%", sign, qoq)
}

fun formatShareholdingPdfValue(metric: ShareholdingPdfMetric?): String =
    formatShareholdingFPctValue(metric?.qoqChangePct)

private fun formatCompactShareholdingFPctValue(qoqPct: Double?): String {
    val qoq = qoqPct?.takeIf { it.isFinite() } ?: return "—"
    val sign = if (qoq >= 0.0) "+" else ""
    return String.format(Locale.US, "%s%.1f%%", sign, qoq)
}

private fun formatCompactCardSignedPercent(value: Double, wholeIfLarge: Boolean = false): String {
    if (!value.isFinite()) return "—"
    val sign = if (value > 0.0) "+" else ""
    val absVal = kotlin.math.abs(value)
    return when {
        wholeIfLarge && absVal >= 100.0 -> String.format(Locale.US, "%s%.0f%%", sign, value)
        wholeIfLarge && absVal >= 10.0 -> String.format(Locale.US, "%s%.0f%%", sign, value)
        else -> String.format(Locale.US, "%s%.1f%%", sign, value)
    }
}

private fun formatCompactCardUnsignedPercent(value: Double): String {
    if (!value.isFinite()) return "—"
    return if (kotlin.math.abs(value) >= 100.0) {
        String.format(Locale.US, "+%.0f%%", value)
    } else {
        String.format(Locale.US, "+%.1f%%", value)
    }
}

fun shareholdingFPctColors(
    qoqPct: Double?,
    marketColors: MarketColors,
    neutralBg: Color
): Pair<Color, Color> {
    val qoq = qoqPct?.takeIf { it.isFinite() }
        ?: return marketColors.subtleText to neutralBg
    return if (qoq >= 0.0) {
        marketColors.gain to marketColors.gainContainer
    } else {
        marketColors.loss to marketColors.lossContainer
    }
}

fun shareholdingPdfColors(
    metric: ShareholdingPdfMetric?,
    marketColors: MarketColors,
    neutralBg: Color
): Pair<Color, Color> = shareholdingFPctColors(
    qoqPct = metric?.qoqChangePct,
    marketColors = marketColors,
    neutralBg = neutralBg
)

@Composable
private fun CompactReturnScorePair(
    summary: ReturnScoreSummary,
    textColor: Color,
    bgColor: Color,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Text(
            text = "RS",
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
            color = LocalMarketColors.current.subtleText,
            maxLines = 1,
            softWrap = false
        )
        AnimatedScoreBadgeSurface(
            valueKey = summary.takeIf { it.hasAnyMultiPeriodData }?.returnScore,
            targetContainerColor = bgColor,
            shape = RoundedCornerShape(4.dp)
        ) {
            Text(
                text = if (summary.hasAnyMultiPeriodData) {
                    "${summary.returnScore}·${summary.rating.shortCode}"
                } else {
                    "—"
                },
                style = TabularPriceStyle.copy(fontSize = 9.5.sp, fontWeight = FontWeight.Bold),
                color = textColor,
                modifier = Modifier.padding(horizontal = 3.5.dp, vertical = 1.dp),
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun ReturnScoreBadgeColumn(
    summary: ReturnScoreSummary,
    textColor: Color,
    bgColor: Color,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
        Text(
            text = "RS",
            style = MaterialTheme.typography.labelSmall,
            color = LocalMarketColors.current.subtleText,
            maxLines = 1
        )
        Spacer(modifier = Modifier.height(1.dp))
        AnimatedScoreBadgeSurface(
            valueKey = summary.takeIf { it.hasAnyMultiPeriodData }?.returnScore,
            targetContainerColor = bgColor,
            shape = RoundedCornerShape(5.dp)
        ) {
            Text(
                text = if (summary.hasAnyMultiPeriodData) {
                    "${summary.returnScore} · ${summary.rating.shortCode}"
                } else {
                    "—"
                },
                style = TabularPriceStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold),
                color = textColor,
                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

fun formatReturnPercent(value: Double?, fallbackNa: String = "N/A"): String {
    val v = value?.takeIf { it.isFinite() } ?: return fallbackNa
    val sign = if (v >= 0.0) "+" else ""
    return if (kotlin.math.abs(v) >= 100.0) {
        String.format(Locale.US, "%s%.0f%%", sign, v)
    } else {
        String.format(Locale.US, "%s%.1f%%", sign, v)
    }
}

fun returnScoreColors(
    rating: ReturnScoreRating,
    hasData: Boolean,
    marketColors: MarketColors,
    neutralBg: Color
): Pair<Color, Color> {
    if (!hasData) return marketColors.subtleText to neutralBg
    return when (rating) {
        ReturnScoreRating.STRONG -> marketColors.gain to marketColors.gainContainer
        ReturnScoreRating.MODERATE -> marketColors.signalAmber to marketColors.signalAmberContainer
        ReturnScoreRating.WEAK -> marketColors.loss to marketColors.lossContainer
    }
}

fun shareholdingScoreColors(
    rating: ShareholdingScoreRating,
    hasData: Boolean,
    marketColors: MarketColors,
    neutralBg: Color
): Pair<Color, Color> {
    if (!hasData) return marketColors.subtleText to neutralBg
    return when (rating) {
        ShareholdingScoreRating.STRONG, ShareholdingScoreRating.GOOD ->
            marketColors.gain to marketColors.gainContainer
        ShareholdingScoreRating.CAUTION ->
            marketColors.signalAmber to marketColors.signalAmberContainer
        ShareholdingScoreRating.WEAK ->
            marketColors.loss to marketColors.lossContainer
    }
}

fun formatHoldingPercent(value: Double?, fallbackNa: String = "N/A"): String {
    val v = value?.takeIf { it.isFinite() } ?: return fallbackNa
    return String.format(Locale.US, "%.1f%%", v)
}

fun formatShareholdingDelta(value: Double?, fallbackNa: String = "N/A"): String {
    val v = value?.takeIf { it.isFinite() } ?: return fallbackNa
    val sign = if (v >= 0.0) "+" else ""
    return String.format(Locale.US, "%s%.2f%%", sign, v)
}

fun scoreColors(rating: ScoreRating, marketColors: MarketColors): Pair<Color, Color> {
    return when (rating) {
        ScoreRating.STRONG_BUY -> marketColors.strongGain to marketColors.strongGainContainer
        ScoreRating.BUY -> marketColors.gain to marketColors.gainContainer
        ScoreRating.NEUTRAL -> marketColors.signalAmber to marketColors.signalAmberContainer
        ScoreRating.SELL -> marketColors.loss to marketColors.lossContainer
        ScoreRating.STRONG_SELL -> marketColors.strongLoss to marketColors.strongLossContainer
    }
}

@Composable
fun QuoteTimestampBadge(
    lastUpdatedMillis: Long,
    isFromCache: Boolean,
    modifier: Modifier = Modifier,
    exchangeTimestampMillis: Long = 0L
) {
    if (lastUpdatedMillis <= 0L && exchangeTimestampMillis <= 0L) return
    val marketColors = LocalMarketColors.current
    val isMarketOpen = com.example.util.MarketHoursUtil.isIndianMarketOpen()
    val isStale = isMarketOpen && FinancialAnalysisCalculator.isQuoteStale(
        lastUpdatedMillis = lastUpdatedMillis,
        isFromCache = isFromCache
    )
    val timeText = com.example.util.MarketHoursUtil.formatExchangeQuoteTimestamp(
        exchangeTimestampMillis = exchangeTimestampMillis,
        fallbackUpdatedMillis = lastUpdatedMillis,
        includeDateWhenClosed = true
    )
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        modifier = modifier
    ) {
        if (isStale) {
            Box(
                modifier = Modifier
                    .size(5.dp)
                    .clip(CircleShape)
                    .background(marketColors.signalAmber)
            )
        }
        Text(
            text = timeText,
            style = TabularPriceStyle.copy(
                fontSize = 8.5.sp,
                lineHeight = 10.sp
            ),
            color = if (isStale) marketColors.signalAmber else marketColors.subtleText,
            maxLines = 1,
            softWrap = false
        )
    }
}
