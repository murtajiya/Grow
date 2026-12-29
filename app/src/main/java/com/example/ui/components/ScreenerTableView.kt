package com.example.ui.components

import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.repository.QuoteHub
import com.example.data.repository.TechnicalScoreHub
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.model.IntradayStock
import com.example.domain.model.SortOption
import com.example.ui.theme.LocalMarketColors
import com.example.ui.theme.TabularPriceStyle

@Composable
fun ScreenerTableView(
    stocks: List<IntradayStock>,
    watchlistSymbols: Set<String>,
    activeSort: SortOption,
    onSelectSort: (SortOption) -> Unit,
    onStockClick: (String) -> Unit,
    onToggleWatchlist: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val marketColors = LocalMarketColors.current
    val horizontalScrollState = rememberScrollState()
    val listState = rememberLazyListState()
    val uniqueStocks = remember(stocks) { stocks.distinctBy { it.metadata.symbol } }

    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag("screener_table_view")
    ) {
        // Table Header Row (Sticky Stock Col + Horizontally Scrollable Columns)
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
            border = BorderStroke(1.dp, marketColors.cardBorder)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .width(126.dp)
                        .padding(start = 14.dp, end = 6.dp)
                ) {
                    Text(
                        text = "STOCK",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = marketColors.subtleText
                    )
                }

                Row(
                    modifier = Modifier
                        .weight(1f)
                        .horizontalScroll(horizontalScrollState),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SortableHeaderCell("% Chg", 76.dp, activeSort == SortOption.CHANGE_DESC || activeSort == SortOption.CHANGE_ASC) {
                        onSelectSort(
                            if (activeSort == SortOption.CHANGE_DESC) SortOption.CHANGE_ASC else SortOption.CHANGE_DESC
                        )
                    }
                    SortableHeaderCell("Vol 1W%", 84.dp, activeSort == SortOption.VOL_WEEK_AVG_DESC) {
                        onSelectSort(SortOption.VOL_WEEK_AVG_DESC)
                    }
                    SortableHeaderCell("H% (52W)", 82.dp, activeSort == SortOption.DOWN_52W_HIGH_DESC) {
                        onSelectSort(SortOption.DOWN_52W_HIGH_DESC)
                    }
                    SortableHeaderCell("L% (52W)", 82.dp, activeSort == SortOption.UP_52W_LOW_DESC) {
                        onSelectSort(SortOption.UP_52W_LOW_DESC)
                    }
                    SortableHeaderCell("TS", 86.dp, activeSort == SortOption.TECH_SCORE_DESC) {
                        onSelectSort(SortOption.TECH_SCORE_DESC)
                    }
                    SortableHeaderCell("FS", 86.dp, activeSort == SortOption.FUND_SCORE_DESC) {
                        onSelectSort(SortOption.FUND_SCORE_DESC)
                    }
                    SortableHeaderCell("RS", 78.dp, activeSort == SortOption.RETURN_SCORE_DESC) {
                        onSelectSort(SortOption.RETURN_SCORE_DESC)
                    }
                    SortableHeaderCell("F%", 82.dp, activeSort == SortOption.PDF_CHANGE_DESC) {
                        onSelectSort(SortOption.PDF_CHANGE_DESC)
                    }
                    Spacer(modifier = Modifier.width(48.dp))
                }
            }
        }

        val hubScores by TechnicalScoreHub.scores.collectAsStateWithLifecycle()
        val unifiedScores by com.example.domain.indicator.UnifiedScoreEngine.scores.collectAsStateWithLifecycle()
        val liveQuotes by QuoteHub.sharedLiveQuotes.collectAsStateWithLifecycle()

        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize()
        ) {
            items(uniqueStocks, key = { it.metadata.symbol }) { rawStock ->
                val liveSnap = QuoteHub.resolveLiveSnapshot(liveQuotes, rawStock.metadata.symbol)
                val stock = if (liveSnap != null) {
                    val nextLtp = if (liveSnap.ltp.isFinite() && liveSnap.ltp > 0.0) liveSnap.ltp else rawStock.lastPrice
                    val nextChgPct = if (liveSnap.changePct.isFinite()) liveSnap.changePct else rawStock.changePercent
                    rawStock.copy(
                        lastPrice = nextLtp,
                        changePercent = nextChgPct,
                        volume = if (liveSnap.volume > 0L) liveSnap.volume else rawStock.volume,
                        exchangeTimestampMillis = liveSnap.exchangeTimestampMillis.takeIf { it > 0L } ?: rawStock.exchangeTimestampMillis,
                        lastUpdatedMillis = liveSnap.fetchedAtMillis.takeIf { it > 0L } ?: rawStock.lastUpdatedMillis,
                        isFromCache = if (liveSnap.fetchedAtMillis > 0L) false else rawStock.isFromCache,
                        volumeVsWeekAvgPercent = liveSnap.vgPct ?: rawStock.volumeVsWeekAvgPercent
                    )
                } else {
                    rawStock
                }
                val isPositive = stock.change >= 0
                val changeColor = if (isPositive) marketColors.gain else marketColors.loss
                val volWeekColor = if (stock.volumeVsWeekAvgPercent >= 0) marketColors.gain else marketColors.loss
                val uScores = com.example.domain.indicator.UnifiedScoreEngine.resolve(unifiedScores, stock.metadata.symbol)
                val hubTs = TechnicalScoreHub.resolve(hubScores, stock.metadata.symbol, "15m")
                    ?: TechnicalScoreHub.resolve(hubScores, stock.metadata.symbol, "1D")
                val effectiveTsScore = liveSnap?.tsScore ?: hubTs?.score ?: uScores?.tsScore ?: stock.technicals.technicalScore
                val effectiveTsRating = liveSnap?.tsRating ?: hubTs?.scoreRating ?: uScores?.tsRating ?: stock.technicals.technicalRating
                val effectiveFsScore = uScores?.fsScore ?: stock.fundamentalSummary.fundamentalScore
                val effectiveFsRating = uScores?.fsRating ?: stock.fundamentalSummary.fundamentalRating
                val (tsColor, tsBg) = scoreColors(effectiveTsRating, marketColors)
                val (fsColor, fsBg) = scoreColors(effectiveFsRating, marketColors)
                val isPinned = stock.metadata.symbol in watchlistSymbols

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onStockClick(stock.metadata.symbol) }
                        .background(MaterialTheme.colorScheme.surface)
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier
                            .width(126.dp)
                            .padding(start = 14.dp, end = 6.dp)
                    ) {
                        Text(
                            text = stock.metadata.ticker,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${stock.metadata.exchange} • ${stock.metadata.sector}",
                            style = MaterialTheme.typography.labelSmall,
                            color = marketColors.subtleText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (stock.lastUpdatedMillis > 0L) {
                            QuoteTimestampBadge(
                                lastUpdatedMillis = stock.lastUpdatedMillis,
                                isFromCache = stock.isFromCache,
                                exchangeTimestampMillis = stock.exchangeTimestampMillis
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .horizontalScroll(horizontalScrollState),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ValueCell(Formatters.formatSignedPercent(stock.changePercent), 76.dp, changeColor)
                        ValueCell(Formatters.formatSignedPercent(stock.volumeVsWeekAvgPercent), 84.dp, volWeekColor)
                        ValueCell(
                            String.format("%.1f%%", stock.downFrom52WHighPercent),
                            82.dp,
                            if (stock.downFrom52WHighPercent >= -5.0) marketColors.gain else marketColors.loss
                        )
                        ValueCell(String.format("+%.1f%%", stock.upFrom52WLowPercent), 82.dp, marketColors.gain)
                        ScorePillCell(
                            text = "$effectiveTsScore ${effectiveTsRating.shortCode}",
                            width = 86.dp,
                            textColor = tsColor,
                            bgColor = tsBg
                        )
                        val rs = uScores?.rsSummary ?: stock.returnSummary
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
                        ScorePillCell(
                            text = "$effectiveFsScore ${effectiveFsRating.shortCode}",
                            width = 86.dp,
                            textColor = fsColor,
                            bgColor = fsBg,
                            valueKey = effectiveFsScore
                        )
                        ScorePillCell(
                            text = if (rs.hasAnyMultiPeriodData) "${rs.returnScore} ${rs.rating.shortCode}" else "—",
                            width = 78.dp,
                            textColor = rsColor,
                            bgColor = rsBg,
                            valueKey = rs.takeIf { it.hasAnyMultiPeriodData }?.returnScore
                        )
                        ScorePillCell(
                            text = formatShareholdingFPctValue(effectiveFPctQoq),
                            width = 82.dp,
                            textColor = pdfColor,
                            bgColor = pdfBg
                        )
                        IconButton(
                            onClick = { onToggleWatchlist(stock.metadata.symbol) },
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(
                                imageVector = if (isPinned) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                                contentDescription = "Toggle watchlist",
                                tint = if (isPinned) MaterialTheme.colorScheme.primary else marketColors.subtleText,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
                HorizontalDivider(color = marketColors.cardBorder.copy(alpha = 0.4f))
            }
            item { Spacer(modifier = Modifier.height(20.dp)) }
        }
    }
}

@Composable
private fun SortableHeaderCell(
    title: String,
    width: Dp,
    isActive: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .width(width)
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (isActive) FontWeight.Bold else FontWeight.SemiBold,
            color = if (isActive) MaterialTheme.colorScheme.primary else LocalMarketColors.current.subtleText,
            maxLines = 1
        )
        if (isActive) {
            Icon(
                imageVector = Icons.Rounded.ArrowDropDown,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

@Composable
private fun ValueCell(text: String, width: Dp, color: Color) {
    Text(
        text = text,
        style = TabularPriceStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
        color = color,
        textAlign = TextAlign.End,
        maxLines = 1,
        modifier = Modifier
            .width(width)
            .padding(horizontal = 6.dp)
    )
}

@Composable
private fun ScorePillCell(
    text: String,
    width: Dp,
    textColor: Color,
    bgColor: Color,
    valueKey: Any? = text
) {
    Box(
        modifier = Modifier
            .width(width)
            .padding(horizontal = 6.dp),
        contentAlignment = Alignment.CenterEnd
    ) {
        AnimatedScoreBadgeSurface(
            valueKey = valueKey,
            targetContainerColor = bgColor,
            shape = RoundedCornerShape(6.dp)
        ) {
            Text(
                text = text,
                style = TabularPriceStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold),
                color = textColor,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                maxLines = 1
            )
        }
    }
}
