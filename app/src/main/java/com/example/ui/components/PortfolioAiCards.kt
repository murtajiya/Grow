package com.example.ui.components

import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.repository.QuoteHub
import com.example.data.repository.TechnicalScoreHub
import com.example.data.repository.VolumeGainerBand
import com.example.data.repository.VolumeGainerEngine
import com.example.data.repository.VolumeGainerResult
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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.ShowChart
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.model.AiPortfolioReview
import com.example.domain.model.AiStockAnalysis
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.IntradayStock
import com.example.domain.model.PortfolioHolding
import com.example.domain.model.ShareholdingScoreSummary
import com.example.domain.model.StockActionVerdict
import com.example.domain.model.StockSwotAnalysis
import com.example.domain.model.SwotUiState
import com.example.domain.model.normalizeStockActionVerdict
import com.example.ui.theme.LocalMarketColors
import com.example.ui.theme.MarketColors
import com.example.ui.theme.TabularPriceStyle
import com.example.ui.viewmodel.AiPortfolioUiState
import com.example.ui.viewmodel.AiStockUiState
import com.example.ui.viewmodel.PortfolioHoldingUi
import com.example.ui.viewmodel.PortfolioUiState

@Composable
fun PortfolioSummaryAndAiReviewCard(
    uiState: PortfolioUiState,
    onReviewPortfolioAi: () -> Unit,
    modifier: Modifier = Modifier
) {
    val marketColors = LocalMarketColors.current
    val pnlPositive = uiState.totalPnl >= 0.0
    val pnlColor = if (pnlPositive) marketColors.gain else marketColors.loss

    val formattedCurrentValue = remember(uiState.totalCurrentValue) {
        Formatters.formatInr(uiState.totalCurrentValue, decimals = 0)
    }
    val formattedTotalPnl = remember(uiState.totalPnl, uiState.totalPnlPercent) {
        com.example.widget.PortfolioWidgetDataStore.formatSignedCompactInrWithPct(
            amountInr = uiState.totalPnl,
            pct = uiState.totalPnlPercent,
            pctDecimals = 2
        )
    }
    val avgFsText = remember(uiState.avgFundamentalScore) {
        "${uiState.avgFundamentalScore}/100"
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, marketColors.cardBorder),
        modifier = modifier
            .fillMaxWidth()
            .testTag("portfolio_summary_card")
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = "AI Portfolio TS & FS Health",
                        style = MaterialTheme.typography.titleSmall.copy(fontSize = 12.5.sp),
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.width(6.dp))
                FilledTonalButton(
                    onClick = onReviewPortfolioAi,
                    enabled = uiState.portfolioAiState !is AiPortfolioUiState.Loading,
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 9.dp, vertical = 0.dp),
                    modifier = Modifier
                        .height(28.dp)
                        .testTag("portfolio_ai_review_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = "Run AI portfolio review",
                        modifier = Modifier.size(13.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = when (uiState.portfolioAiState) {
                            is AiPortfolioUiState.Loading -> "Analyzing..."
                            is AiPortfolioUiState.Success -> "Refresh"
                            else -> "AI Review"
                        },
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.SemiBold
                        ),
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }

            Spacer(modifier = Modifier.height(7.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                PortfolioMetricItem(
                    label = "Holdings",
                    value = "${uiState.holdings.size}",
                    modifier = Modifier.weight(0.68f)
                )
                PortfolioMetricItem(
                    label = "Current Value",
                    value = formattedCurrentValue,
                    modifier = Modifier.weight(1.15f)
                )
                PortfolioMetricItem(
                    label = "Total P&L",
                    value = formattedTotalPnl,
                    valueColor = pnlColor,
                    modifier = Modifier.weight(1.42f)
                )
                PortfolioMetricItem(
                    label = "Avg FS",
                    value = avgFsText,
                    valueColor = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(0.75f)
                )
            }

            when (val ai = uiState.portfolioAiState) {
                AiPortfolioUiState.Idle -> Unit
                AiPortfolioUiState.Loading -> {
                    Spacer(modifier = Modifier.height(5.dp))
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = "Analyzing sector mix, multi-timeframe TS & FS growth...",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = marketColors.subtleText
                    )
                }
                is AiPortfolioUiState.Error -> {
                    Spacer(modifier = Modifier.height(5.dp))
                    AiErrorBanner(
                        message = ai.message,
                        onRetry = onReviewPortfolioAi,
                        testTag = "portfolio_ai_review_error"
                    )
                }
                is AiPortfolioUiState.Success -> {
                    Spacer(modifier = Modifier.height(5.dp))
                    PortfolioAiReviewPanel(review = ai.review)
                }
            }
        }
    }
}

@Composable
private fun PortfolioAiReviewPanel(review: AiPortfolioReview) {
    val marketColors = LocalMarketColors.current
    var expanded by rememberSaveable("portfolio_ai_review_expanded") { mutableStateOf(false) }
    val (badgeColor, badgeBg) = when {
        review.overallHealth.contains("Strong", ignoreCase = true) ->
            marketColors.gain to marketColors.gainContainer
        review.overallHealth.contains("Risk", ignoreCase = true) ->
            marketColors.loss to marketColors.lossContainer
        else ->
            marketColors.signalAmber to marketColors.signalAmberContainer
    }

    Surface(
        shape = RoundedCornerShape(9.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("portfolio_ai_review_result")
    ) {
        Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(6.dp))
                    .clickable { expanded = !expanded }
                    .padding(vertical = 1.dp)
                    .testTag("portfolio_ai_review_toggle"),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = "Portfolio Verdict",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Surface(shape = RoundedCornerShape(5.dp), color = badgeBg) {
                        Text(
                            text = review.overallHealth,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                            fontWeight = FontWeight.Bold,
                            color = badgeColor,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                        )
                    }
                }
                Icon(
                    imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = if (expanded) "Collapse Portfolio Verdict" else "Expand Portfolio Verdict",
                    tint = marketColors.subtleText,
                    modifier = Modifier.size(18.dp)
                )
            }
            if (review.headline.isNotBlank()) {
                Text(
                    text = review.headline,
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp, lineHeight = 14.sp),
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = if (expanded) Int.MAX_VALUE else 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            AnimatedVisibility(
                visible = expanded,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (review.multiTimeframeMomentum.isNotBlank()) {
                        AiSectionText("Multi-Timeframe TS", review.multiTimeframeMomentum)
                    }
                    if (review.fundamentalQualitySummary.isNotBlank()) {
                        AiSectionText("Fundamental Quality (FS)", review.fundamentalQualitySummary)
                    }
                    if (review.sectorAndDiversification.isNotBlank()) {
                        AiSectionText("Allocation & Mix", review.sectorAndDiversification)
                    }
                    if (review.topStrengths.isNotEmpty()) {
                        AiBulletList("Strengths", review.topStrengths, marketColors.gain)
                    }
                    if (review.watchouts.isNotEmpty()) {
                        AiBulletList("Watchouts", review.watchouts, marketColors.signalAmber)
                    }
                }
            }
        }
    }
}

internal enum class HoldingOverallSentiment(val label: String) {
    BULLISH("Bullish"),
    NEUTRAL("Neutral"),
    BEARISH("Bearish")
}

internal fun resolveHoldingOverallSentiment(
    aiState: AiStockUiState,
    swotState: SwotUiState,
    stock: IntradayStock?
): HoldingOverallSentiment {
    fun scoreStance(raw: String?): Int? {
        val text = raw?.trim()?.takeIf { it.isNotBlank() } ?: return null
        return when {
            text.contains("Bearish", ignoreCase = true) ||
                text.contains("Caution", ignoreCase = true) ||
                text.contains("Negative", ignoreCase = true) ||
                text.contains("Sell", ignoreCase = true) ||
                text.contains("Weak", ignoreCase = true) -> -1
            text.contains("Bullish", ignoreCase = true) ||
                text.contains("Positive", ignoreCase = true) ||
                text.contains("Strong", ignoreCase = true) ||
                text.contains("Buy", ignoreCase = true) -> 1
            else -> 0
        }
    }

    val aiScore = (aiState as? AiStockUiState.Success)?.analysis?.stance?.let(::scoreStance)
    val activeSwot = when (swotState) {
        is SwotUiState.Success -> swotState.analysis
        is SwotUiState.Loading -> swotState.cachedAnalysis
        is SwotUiState.Error -> swotState.cachedAnalysis
        SwotUiState.Idle -> null
    }
    val swotScore = activeSwot?.overallStance?.let(::scoreStance)

    val combined = listOfNotNull(aiScore, swotScore)
    if (combined.isNotEmpty()) {
        val total = combined.sum()
        return when {
            total > 0 -> HoldingOverallSentiment.BULLISH
            total < 0 -> HoldingOverallSentiment.BEARISH
            else -> HoldingOverallSentiment.NEUTRAL
        }
    }

    if (stock != null) {
        val blended = (stock.fundamentalSummary.fundamentalScore + stock.technicals.technicalScore) / 2.0
        return when {
            blended >= 62.0 -> HoldingOverallSentiment.BULLISH
            blended <= 42.0 -> HoldingOverallSentiment.BEARISH
            else -> HoldingOverallSentiment.NEUTRAL
        }
    }
    return HoldingOverallSentiment.NEUTRAL
}

internal fun computeFallbackActionVerdict(
    stock: IntradayStock,
    swot: StockSwotAnalysis?,
    shareholdingScore: ShareholdingScoreSummary? = null
): StockActionVerdict {
    val unified = com.example.domain.indicator.UnifiedScoreEngine.resolveOrCompute(stock)
    val scores = mutableListOf(
        unified.fsScore.toDouble(),
        unified.tsScore.toDouble()
    )
    unified.rsScore?.let { scores.add(it.toDouble()) }
    unified.ssScore?.let { scores.add(it.toDouble()) }
    unified.msScore?.let { scores.add(it.toDouble()) }
    unified.masScore?.let { scores.add(it.toDouble()) }
    val base = scores.average()
    val swotAdjustment = if (swot != null) {
        val netSwot = (swot.strengths.size + swot.opportunities.size) -
            (swot.weaknesses.size + swot.threats.size)
        (netSwot * 2.5).coerceIn(-12.0, 12.0)
    } else {
        0.0
    }
    val composite = (base + swotAdjustment).coerceIn(0.0, 100.0)
    return StockActionVerdict.fromScore(composite)
}

internal fun resolveHoldingActionVerdict(
    aiState: AiStockUiState,
    swotState: SwotUiState,
    stock: IntradayStock,
    shareholdingScore: ShareholdingScoreSummary? = null
): StockActionVerdict {
    val aiAnalysis = (aiState as? AiStockUiState.Success)?.analysis
    if (aiAnalysis != null) {
        normalizeStockActionVerdict(aiAnalysis.action)?.let { return it }
        normalizeStockActionVerdict(aiAnalysis.stance)?.let { return it }
    }
    val activeSwot = when (swotState) {
        is SwotUiState.Success -> swotState.analysis
        is SwotUiState.Loading -> swotState.cachedAnalysis
        is SwotUiState.Error -> swotState.cachedAnalysis
        SwotUiState.Idle -> null
    }
    return computeFallbackActionVerdict(stock, activeSwot, shareholdingScore)
}

internal fun stockActionVerdictColors(
    verdict: StockActionVerdict,
    marketColors: MarketColors
): Pair<Color, Color> = when (verdict) {
    StockActionVerdict.STRONG_BUY -> marketColors.strongGain to marketColors.strongGainContainer
    StockActionVerdict.BUY -> marketColors.gain to marketColors.gainContainer
    StockActionVerdict.HOLD -> marketColors.signalAmber to marketColors.signalAmberContainer
    StockActionVerdict.SELL -> marketColors.loss to marketColors.lossContainer
    StockActionVerdict.STRONG_SELL -> marketColors.strongLoss to marketColors.strongLossContainer
}

@Composable
private fun HoldingParameterBox(
    borderColor: Color,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        border = BorderStroke(1.dp, borderColor.copy(alpha = 0.85f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 9.dp, vertical = 8.dp),
            content = content
        )
    }
}

@Composable
fun PortfolioHoldingCard(
    item: PortfolioHoldingUi,
    isWatchlisted: Boolean,
    onOpenChart: (String) -> Unit,
    onToggleWatchlist: (String) -> Unit,
    onEditPosition: (PortfolioHolding) -> Unit,
    onRemove: (String) -> Unit,
    onAnalyzeAi: (IntradayStock) -> Unit,
    onAnalyzeSwot: (IntradayStock, Boolean) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier
) {
    val marketColors = LocalMarketColors.current
    val holding = item.holding
    val liveQuotes by QuoteHub.sharedLiveQuotes.collectAsStateWithLifecycle()
    val liveSnap = QuoteHub.resolveLiveSnapshot(liveQuotes, holding.symbol)
    val stock = item.stock?.let { raw ->
        if (liveSnap != null) {
            raw.copy(
                lastPrice = if (liveSnap.ltp.isFinite() && liveSnap.ltp > 0.0) liveSnap.ltp else raw.lastPrice,
                changePercent = if (liveSnap.changePct.isFinite()) liveSnap.changePct else raw.changePercent,
                volume = if (liveSnap.volume > 0L) liveSnap.volume else raw.volume,
                exchangeTimestampMillis = liveSnap.exchangeTimestampMillis.takeIf { it > 0L } ?: raw.exchangeTimestampMillis,
                lastUpdatedMillis = liveSnap.fetchedAtMillis.takeIf { it > 0L } ?: raw.lastUpdatedMillis,
                isFromCache = if (liveSnap.fetchedAtMillis > 0L) false else raw.isFromCache,
                volumeVsWeekAvgPercent = liveSnap.vgPct ?: raw.volumeVsWeekAvgPercent
            )
        } else {
            raw
        }
    }
    val liveCurrentValue = if (stock != null && holding.quantity > 0.0 && stock.lastPrice > 0.0) {
        holding.quantity * stock.lastPrice
    } else {
        item.currentValue
    }
    val liveInvested = if (holding.quantity > 0.0 && holding.avgBuyPrice > 0.0) {
        holding.quantity * holding.avgBuyPrice
    } else {
        item.investedValue
    }
    val livePnl = liveCurrentValue - liveInvested
    val livePnlPercent = if (liveInvested > 0.0) (livePnl / liveInvested) * 100.0 else item.pnlPercent
    val ticker = stock?.metadata?.ticker ?: holding.symbol.substringBefore('.')
    var isAnalysisExpanded by rememberSaveable("ai_swot_expanded_${holding.symbol}") { mutableStateOf(false) }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, marketColors.cardBorder),
        modifier = modifier
            .fillMaxWidth()
            .testTag("portfolio_card_$ticker")
    ) {
        Column(modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onOpenChart(holding.symbol) }
                        .padding(vertical = 1.dp)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(26.dp)
                            .clip(RoundedCornerShape(7.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                    ) {
                        Text(
                            text = ticker.take(2),
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = ticker,
                                style = MaterialTheme.typography.titleSmall.copy(fontSize = 12.5.sp, lineHeight = 15.sp),
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            Surface(
                                shape = RoundedCornerShape(4.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant
                            ) {
                                Text(
                                    text = stock?.metadata?.exchange ?: if (holding.symbol.endsWith(".BO")) "BSE" else "NSE",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp, lineHeight = 10.sp),
                                    color = marketColors.subtleText,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 3.5.dp, vertical = 0.5.dp)
                                )
                            }
                        }
                        Text(
                            text = stock?.let { "${it.metadata.companyName} • ${it.metadata.sector}" }
                                ?: "Syncing live market quote...",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp, lineHeight = 12.sp),
                            color = marketColors.subtleText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Spacer(modifier = Modifier.width(4.dp))

                if (stock != null) {
                    val isPos = stock.change >= 0
                    val deltaColor = if (isPos) marketColors.gain else marketColors.loss
                    val deltaBg = if (isPos) marketColors.gainContainer else marketColors.lossContainer
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = Formatters.formatInr(stock.lastPrice),
                            style = TabularPriceStyle.copy(fontSize = 12.sp, lineHeight = 14.sp, fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            softWrap = false
                        )
                        Surface(shape = RoundedCornerShape(4.dp), color = deltaBg) {
                            Text(
                                text = Formatters.formatSignedPercent(stock.changePercent),
                                style = TabularPriceStyle.copy(fontSize = 9.sp, lineHeight = 11.sp, fontWeight = FontWeight.SemiBold),
                                color = deltaColor,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 0.5.dp)
                            )
                        }
                        if (stock.lastUpdatedMillis > 0L) {
                            QuoteTimestampBadge(
                                lastUpdatedMillis = stock.lastUpdatedMillis,
                                isFromCache = stock.isFromCache,
                                exchangeTimestampMillis = stock.exchangeTimestampMillis
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(26.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { onEditPosition(holding) }
                            .testTag("portfolio_edit_$ticker")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Edit,
                            contentDescription = "Edit $ticker quantity and buy price",
                            tint = marketColors.subtleText,
                            modifier = Modifier.size(15.dp)
                        )
                    }

                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(26.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { onRemove(holding.symbol) }
                            .testTag("portfolio_remove_$ticker")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = "Remove $ticker from portfolio",
                            tint = marketColors.loss,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Box 1 — Holding Snapshot: Qty | Avg Buy | Value | P&L
            val pnlPositive = livePnl >= 0.0
            val pnlColor = if (pnlPositive) marketColors.gain else marketColors.loss
            HoldingParameterBox(borderColor = marketColors.cardBorder) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    PortfolioMetricItem(
                        label = "Qty",
                        value = Formatters.formatNumber(holding.quantity, if (holding.quantity % 1.0 == 0.0) 0 else 2),
                        modifier = Modifier.weight(0.7f)
                    )
                    PortfolioMetricItem(
                        label = "Avg Buy",
                        value = Formatters.formatInr(if (holding.avgBuyPrice > 0.0) holding.avgBuyPrice else (stock?.lastPrice ?: 0.0), 1),
                        modifier = Modifier.weight(1.1f)
                    )
                    PortfolioMetricItem(
                        label = "Value",
                        value = Formatters.formatInr(liveCurrentValue, 0),
                        modifier = Modifier.weight(1.1f)
                    )
                    PortfolioMetricItem(
                        label = "P&L",
                        value = "${Formatters.formatSignedPercent(livePnlPercent)}",
                        valueColor = pnlColor,
                        modifier = Modifier.weight(0.9f)
                    )
                }
            }

            if (stock != null) {
                Spacer(modifier = Modifier.height(8.dp))

                // Box 2 — Technical Score (TS): Header + RSI/MACD + 8 timeframe pills bound to TechnicalScoreHub
                val hubScores by TechnicalScoreHub.scores.collectAsStateWithLifecycle()
                val hubHeaderTs = TechnicalScoreHub.resolve(hubScores, holding.symbol, ChartTimeframe.M15)
                    ?: TechnicalScoreHub.resolve(hubScores, holding.symbol, ChartTimeframe.D1)
                val hdrTsScore = liveSnap?.tsScore ?: hubHeaderTs?.score ?: stock.technicals.technicalScore
                val hdrTsRating = liveSnap?.tsRating ?: hubHeaderTs?.scoreRating ?: stock.technicals.technicalRating
                val hdrRsi = hubHeaderTs?.rsi ?: stock.technicals.rsi14
                val hdrMacdBullish = hubHeaderTs?.isMacdBullish ?: stock.technicals.isMacdBullish
                val (hdrTsColor, hdrTsBg) = scoreColors(hdrTsRating, marketColors)
                HoldingParameterBox(borderColor = marketColors.cardBorder) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.weight(1f, fill = false)
                        ) {
                            Text(
                                text = "Technical Score (TS)",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            Surface(
                                shape = RoundedCornerShape(5.dp),
                                color = hdrTsBg,
                                modifier = Modifier.testTag("portfolio_ts_rating_${ticker}")
                            ) {
                                Text(
                                    text = "$hdrTsScore · ${hdrTsRating.label}",
                                    style = TabularPriceStyle.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                                    color = hdrTsColor,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 4.5.dp, vertical = 1.5.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "RSI ${String.format("%.1f", hdrRsi)} • ${if (hdrMacdBullish) "MACD+" else "MACD-"}",
                            style = TabularPriceStyle.copy(fontSize = 9.sp),
                            color = marketColors.subtleText,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                    Spacer(modifier = Modifier.height(5.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(end = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(3.5.dp)
                    ) {
                        ChartTimeframe.entries.forEach { tf ->
                            val hubTf = TechnicalScoreHub.resolve(hubScores, holding.symbol, tf)
                            val fallbackTf = stock.technicalsByTimeframe[tf] ?: stock.technicals
                            val tfScore = hubTf?.score ?: fallbackTf.technicalScore
                            val tfRating = hubTf?.scoreRating ?: fallbackTf.technicalRating
                            val (scoreColor, scoreBg) = scoreColors(tfRating, marketColors)
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = scoreBg,
                                border = BorderStroke(0.5.dp, scoreColor.copy(alpha = 0.25f)),
                                modifier = Modifier.testTag("portfolio_ts_${ticker}_${tf.name.lowercase()}")
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                ) {
                                    Text(
                                        text = tf.label,
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp, lineHeight = 10.sp),
                                        color = marketColors.subtleText,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                    Text(
                                        text = "$tfScore ${tfRating.shortCode}",
                                        style = TabularPriceStyle.copy(fontSize = 9.5.sp, lineHeight = 11.sp, fontWeight = FontWeight.Bold),
                                        color = scoreColor,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                // Box 2b — Volume Gainer (VG): Header + Prev & SMA 5/10/20/30/50/100/200 grid
                val vgMap by VolumeGainerEngine.results.collectAsStateWithLifecycle()
                val vg = remember(vgMap, holding.symbol, stock) {
                    val resolved = VolumeGainerEngine.resolve(vgMap, holding.symbol)
                    if (resolved != null && (stock.volume <= 0L || resolved.currentVolume == stock.volume)) {
                        resolved
                    } else {
                        VolumeGainerEngine.computeImmediate(stock)
                    }
                }
                VolumeGainerHoldingBox(
                    ticker = ticker,
                    vg = vg,
                    fallbackVolume = stock.volume
                )

                Spacer(modifier = Modifier.height(8.dp))

                // Box 3 — Fundamental Score (FS): Header + F% + QoQ/Q(YoY)/TTM/Y(YoY) & Sales/Profit/EPS/EBITDA
                val unifiedScores by com.example.domain.indicator.UnifiedScoreEngine.scores.collectAsStateWithLifecycle()
                val uScores = com.example.domain.indicator.UnifiedScoreEngine.resolve(unifiedScores, holding.symbol)
                val fs = uScores?.fsResult?.summary ?: stock.fundamentalSummary
                val fm = fs.metrics
                val (fsColor, fsBg) = scoreColors(fs.fundamentalRating, marketColors)
                val masScore = uScores?.masScore
                val effectiveFPctQoq = uScores?.ssSummary?.pdfQoqPct?.takeIf { it.isFinite() }
                val (pdfColor, pdfBg) = shareholdingFPctColors(
                    qoqPct = effectiveFPctQoq,
                    marketColors = marketColors,
                    neutralBg = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                )
                HoldingParameterBox(borderColor = marketColors.cardBorder) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Fundamental Score (FS)",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        val totalScore = uScores?.totalScore
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (totalScore != null) {
                                val totColor = when {
                                    totalScore >= 70 -> marketColors.strongGain
                                    totalScore >= 45 -> marketColors.gain
                                    totalScore >= 25 -> marketColors.subtleText
                                    else -> marketColors.loss
                                }
                                AnimatedScoreBadgeSurface(
                                    valueKey = totalScore,
                                    targetContainerColor = totColor.copy(alpha = 0.14f),
                                    shape = RoundedCornerShape(5.dp),
                                    modifier = Modifier.testTag("portfolio_total_${ticker}")
                                ) {
                                    Text(
                                        text = "Total $totalScore",
                                        style = TabularPriceStyle.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                                        color = totColor,
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                    )
                                }
                            }
                            AnimatedScoreBadgeSurface(
                                valueKey = fs.fundamentalScore,
                                targetContainerColor = fsBg,
                                shape = RoundedCornerShape(5.dp),
                                modifier = Modifier.testTag("portfolio_fs_badge_$ticker")
                            ) {
                                Text(
                                    text = "${fs.fundamentalScore}/100 • ${fs.fundamentalRating.label}",
                                    style = TabularPriceStyle.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                                    color = fsColor,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                )
                            }
                            if (masScore != null) {
                                val masColor = when {
                                    masScore >= 70 -> marketColors.strongGain
                                    masScore >= 45 -> marketColors.gain
                                    masScore >= 25 -> marketColors.subtleText
                                    else -> marketColors.loss
                                }
                                Surface(
                                    shape = RoundedCornerShape(5.dp),
                                    color = masColor.copy(alpha = 0.14f),
                                    modifier = Modifier.testTag("portfolio_mas_${ticker}")
                                ) {
                                    Text(
                                        text = "MAS $masScore",
                                        style = TabularPriceStyle.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                                        color = masColor,
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                    )
                                }
                            }
                            Surface(
                                shape = RoundedCornerShape(5.dp),
                                color = pdfBg,
                                modifier = Modifier.testTag("portfolio_f_pct_${ticker}")
                            ) {
                                Text(
                                    text = "F% ${formatShareholdingFPctValue(effectiveFPctQoq)}",
                                    style = TabularPriceStyle.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                                    color = pdfColor,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(5.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        PortfolioMetricItem(
                            label = "QoQ",
                            value = Formatters.formatSignedPercent(fm.qoqGrowthPct),
                            valueColor = if (fm.qoqGrowthPct >= 0) marketColors.gain else marketColors.loss,
                            modifier = Modifier.weight(1f)
                        )
                        PortfolioMetricItem(
                            label = "Q(YoY)",
                            value = Formatters.formatSignedPercent(fm.qoqYoyGrowthPct),
                            valueColor = if (fm.qoqYoyGrowthPct >= 0) marketColors.gain else marketColors.loss,
                            modifier = Modifier.weight(1f)
                        )
                        PortfolioMetricItem(
                            label = "TTM",
                            value = Formatters.formatSignedPercent(fm.ttmGrowthPct),
                            valueColor = if (fm.ttmGrowthPct >= 0) marketColors.gain else marketColors.loss,
                            modifier = Modifier.weight(1f)
                        )
                        PortfolioMetricItem(
                            label = "Y(YoY)",
                            value = Formatters.formatSignedPercent(fm.yoyGrowthPct),
                            valueColor = if (fm.yoyGrowthPct >= 0) marketColors.gain else marketColors.loss,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Spacer(modifier = Modifier.height(4.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        val salesTtm = fm.salesTtmGrowthPct ?: fm.yoyGrowthPct
                        val profitTtm = fm.profitTtmGrowthPct ?: fm.ttmGrowthPct
                        val epsTtm = fm.epsTtmGrowthPct ?: fm.ttmGrowthPct
                        val ebitdaTtm = fm.ebitdaTtmGrowthPct ?: fm.ttmGrowthPct
                        PortfolioMetricItem(
                            label = "Sales",
                            value = Formatters.formatSignedPercent(salesTtm),
                            valueColor = if (salesTtm >= 0) marketColors.gain else marketColors.loss,
                            modifier = Modifier.weight(1f)
                        )
                        PortfolioMetricItem(
                            label = "Profit",
                            value = Formatters.formatSignedPercent(profitTtm),
                            valueColor = if (profitTtm >= 0) marketColors.gain else marketColors.loss,
                            modifier = Modifier.weight(1f)
                        )
                        PortfolioMetricItem(
                            label = "EPS",
                            value = Formatters.formatSignedPercent(epsTtm),
                            valueColor = if (epsTtm >= 0) marketColors.gain else marketColors.loss,
                            modifier = Modifier.weight(1f)
                        )
                        PortfolioMetricItem(
                            label = "EBITDA",
                            value = Formatters.formatSignedPercent(ebitdaTtm),
                            valueColor = if (ebitdaTtm >= 0) marketColors.gain else marketColors.loss,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                // Box 4 — Return Score (RS): Header + 1D% through 5Y% grid
                val rs = stock.returnSummary
                val (rsColor, rsBg) = returnScoreColors(
                    rating = rs.rating,
                    hasData = rs.hasAnyMultiPeriodData,
                    marketColors = marketColors,
                    neutralBg = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                )
                HoldingParameterBox(borderColor = marketColors.cardBorder) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Return Score (RS)",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        AnimatedScoreBadgeSurface(
                            valueKey = rs.takeIf { it.hasAnyMultiPeriodData }?.returnScore,
                            targetContainerColor = rsBg,
                            shape = RoundedCornerShape(5.dp),
                            modifier = Modifier.testTag("portfolio_rs_badge_$ticker")
                        ) {
                            Text(
                                text = if (rs.hasAnyMultiPeriodData) {
                                    "${rs.returnScore}/100 • ${rs.rating.label}"
                                } else {
                                    "— • N/A"
                                },
                                style = TabularPriceStyle.copy(fontSize = 9.5.sp, fontWeight = FontWeight.Bold),
                                color = rsColor,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(5.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        PortfolioReturnMetricCell("1D%", rs.return1D, Modifier.weight(1f))
                        PortfolioReturnMetricCell("1W%", rs.return1W, Modifier.weight(1f))
                        PortfolioReturnMetricCell("1M%", rs.return1M, Modifier.weight(1f))
                        PortfolioReturnMetricCell("3M%", rs.return3M, Modifier.weight(1f))
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Max),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        PortfolioReturnMetricCell("6M%", rs.return6M, Modifier.weight(1f).fillMaxHeight())
                        PortfolioReturnMetricCell("1Y%", rs.return1Y, Modifier.weight(1f).fillMaxHeight())
                        val cagr3YLabel = rs.cagr3Y?.let { "CAGR ${formatReturnPercent(it)}" }
                        PortfolioReturnMetricCell(
                            label = "3Y%",
                            value = rs.return3Y,
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                            subLabel = cagr3YLabel
                        )
                        val cagr5YLabel = rs.cagr5Y?.let { "CAGR ${formatReturnPercent(it)}" }
                        PortfolioReturnMetricCell(
                            label = "5Y%",
                            value = rs.return5Y,
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                            subLabel = cagr5YLabel
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                // Box 5 — Shareholding Score (SS): Header + Promoter / FII / DII / F%
                val ss = uScores?.ssSummary ?: item.shareholdingScore
                val (ssColor, ssBg) = shareholdingScoreColors(
                    rating = ss.rating,
                    hasData = ss.hasData,
                    marketColors = marketColors,
                    neutralBg = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                )
                HoldingParameterBox(borderColor = marketColors.cardBorder) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Shareholding Score (SS)",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        AnimatedScoreBadgeSurface(
                            valueKey = ss.takeIf { it.hasData }?.score,
                            targetContainerColor = ssBg,
                            shape = RoundedCornerShape(5.dp),
                            modifier = Modifier.testTag("portfolio_ss_badge_$ticker")
                        ) {
                            Text(
                                text = if (ss.hasData) {
                                    "SS ${ss.score}/100 • ${ss.displayTierLabel}"
                                } else {
                                    "SS — • N/A"
                                },
                                style = TabularPriceStyle.copy(fontSize = 9.5.sp, fontWeight = FontWeight.Bold),
                                color = ssColor,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(5.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        PortfolioShareholdingMetricCell(
                            label = "Promoter",
                            latestPct = ss.promoterLatestPct,
                            qoqPct = ss.promoterQoqPct,
                            modifier = Modifier.weight(1f)
                        )
                        PortfolioShareholdingMetricCell(
                            label = "FII",
                            latestPct = ss.fiiLatestPct,
                            qoqPct = ss.fiiQoqPct,
                            modifier = Modifier.weight(1f)
                        )
                        PortfolioShareholdingMetricCell(
                            label = "DII",
                            latestPct = ss.diiLatestPct,
                            qoqPct = ss.diiQoqPct,
                            modifier = Modifier.weight(1f)
                        )
                        PortfolioShareholdingMetricCell(
                            label = "F%",
                            latestPct = ss.pdfLatestPct,
                            qoqPct = ss.pdfQoqPct,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = marketColors.cardBorder.copy(alpha = 0.5f)
                )
                Spacer(modifier = Modifier.height(5.dp))

                // Sleek Single-Row Action Bar: Refresh AI + SWOT + Chart + Watchlist Bookmark (All Preserved)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilledTonalButton(
                        onClick = { onAnalyzeAi(stock) },
                        enabled = item.aiState !is AiStockUiState.Loading,
                        shape = RoundedCornerShape(7.dp),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                        modifier = Modifier
                            .weight(1.05f)
                            .height(26.dp)
                            .testTag("portfolio_ai_btn_$ticker")
                    ) {
                        if (item.aiState is AiStockUiState.Loading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(11.dp),
                                strokeWidth = 1.8.dp
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                modifier = Modifier.size(12.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(3.dp))
                        Text(
                            text = when (item.aiState) {
                                is AiStockUiState.Loading -> "Running..."
                                is AiStockUiState.Success -> "Refresh AI"
                                else -> "AI Deep Dive"
                            },
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    OutlinedButton(
                        onClick = {
                            if (item.swotState is SwotUiState.Success) {
                                isAnalysisExpanded = !isAnalysisExpanded
                            } else if (item.swotState !is SwotUiState.Loading) {
                                onAnalyzeSwot(stock, false)
                            }
                        },
                        enabled = item.swotState !is SwotUiState.Loading,
                        shape = RoundedCornerShape(7.dp),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                        modifier = Modifier
                            .weight(0.95f)
                            .height(26.dp)
                            .testTag("portfolio_swot_btn_$ticker")
                    ) {
                        if (item.swotState is SwotUiState.Loading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(11.dp),
                                strokeWidth = 1.8.dp
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.GridView,
                                contentDescription = "SWOT Analysis for $ticker",
                                modifier = Modifier.size(12.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(3.dp))
                        Text(
                            text = when {
                                item.swotState is SwotUiState.Loading -> "SWOT..."
                                item.swotState is SwotUiState.Success && isAnalysisExpanded -> "Hide SWOT"
                                item.swotState is SwotUiState.Success -> "SWOT"
                                else -> "AI SWOT"
                            },
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    OutlinedButton(
                        onClick = { onOpenChart(holding.symbol) },
                        shape = RoundedCornerShape(7.dp),
                        contentPadding = PaddingValues(horizontal = 7.dp, vertical = 0.dp),
                        modifier = Modifier
                            .height(26.dp)
                            .testTag("portfolio_chart_btn_$ticker")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ShowChart,
                            contentDescription = null,
                            modifier = Modifier.size(12.dp)
                        )
                        Spacer(modifier = Modifier.width(3.dp))
                        Text(
                            text = "Chart",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                            maxLines = 1,
                            softWrap = false
                        )
                    }

                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(26.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { onToggleWatchlist(holding.symbol) }
                            .testTag("portfolio_pin_$ticker")
                    ) {
                        Icon(
                            imageVector = if (isWatchlisted) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                            contentDescription = if (isWatchlisted) "Pinned to Watchlist" else "Add to Watchlist",
                            tint = if (isWatchlisted) MaterialTheme.colorScheme.primary else marketColors.subtleText,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(5.dp))

                // Compact Default-Collapsed AI & SWOT Analysis Summary Dropdown
                PortfolioAiSwotDropdownSection(
                    ticker = ticker,
                    stock = stock,
                    shareholdingScore = item.shareholdingScore,
                    aiState = item.aiState,
                    swotState = item.swotState,
                    expanded = isAnalysisExpanded,
                    onToggleExpand = { isAnalysisExpanded = !isAnalysisExpanded },
                    onRetryAi = { onAnalyzeAi(stock) },
                    onRefreshSwot = { onAnalyzeSwot(stock, true) }
                )
            }
        }
    }
}

@Composable
private fun PortfolioAiSwotDropdownSection(
    ticker: String,
    stock: IntradayStock,
    shareholdingScore: ShareholdingScoreSummary,
    aiState: AiStockUiState,
    swotState: SwotUiState,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    onRetryAi: () -> Unit,
    onRefreshSwot: () -> Unit
) {
    val marketColors = LocalMarketColors.current
    val actionVerdict = remember(
        aiState,
        swotState,
        stock.fundamentalSummary.fundamentalScore,
        stock.technicals.technicalScore,
        stock.returnSummary.returnScore,
        stock.returnSummary.hasAnyMultiPeriodData,
        shareholdingScore.hasData,
        shareholdingScore.score
    ) {
        resolveHoldingActionVerdict(aiState, swotState, stock, shareholdingScore)
    }
    val (verdictColor, verdictBg) = stockActionVerdictColors(actionVerdict, marketColors)
    val activeSwot = when (swotState) {
        is SwotUiState.Success -> swotState.analysis
        is SwotUiState.Loading -> swotState.cachedAnalysis
        is SwotUiState.Error -> swotState.cachedAnalysis
        SwotUiState.Idle -> null
    }
    val aiAnalysis = (aiState as? AiStockUiState.Success)?.analysis
    val analysisModeLabel = aiAnalysis?.analysisMode?.takeIf { it.isNotBlank() } ?: "Swing"
    val modeCacheNote = if (analysisModeLabel.equals("Intraday", ignoreCase = true)) {
        "Mode: Intraday • 15m cache"
    } else {
        "Mode: Swing • 24h cache"
    }
    val isAnyLoading = aiState is AiStockUiState.Loading || swotState is SwotUiState.Loading
    val shortSummary = remember(aiState, swotState, stock) {
        when {
            aiAnalysis?.headline?.isNotBlank() == true -> aiAnalysis.headline
            activeSwot?.executiveSummary?.isNotBlank() == true -> activeSwot.executiveSummary
            swotState is SwotUiState.Loading -> swotState.statusMessage
            aiState is AiStockUiState.Loading -> "Generating verified FS/TS, news & corporate action analysis..."
            aiState is AiStockUiState.Error -> aiState.message
            swotState is SwotUiState.Error -> swotState.message
            else -> "FS ${stock.fundamentalSummary.fundamentalScore}/100 (${stock.fundamentalSummary.fundamentalRating.label}) • TS ${stock.technicals.technicalScore}/100 (${stock.technicals.technicalRating.label})"
        }
    }

    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        border = BorderStroke(0.75.dp, verdictColor.copy(alpha = 0.35f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("portfolio_ai_swot_dropdown_$ticker")
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            // Compact Screener-style dropdown header (always visible)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(onClick = onToggleExpand)
                    .padding(vertical = 1.dp)
                    .testTag("portfolio_ai_swot_toggle_$ticker"),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(13.dp)
                    )
                    Text(
                        text = "AI & SWOT Analysis",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Surface(
                        shape = RoundedCornerShape(5.dp),
                        color = verdictBg,
                        modifier = Modifier.testTag("portfolio_ai_swot_verdict_$ticker")
                    ) {
                        Text(
                            text = actionVerdict.label,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, lineHeight = 11.sp),
                            fontWeight = FontWeight.Bold,
                            color = verdictColor,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.width(4.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    if (isAnyLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(11.dp),
                            strokeWidth = 1.8.dp
                        )
                    } else if (activeSwot != null) {
                        Text(
                            text = "S${activeSwot.strengths.size} W${activeSwot.weaknesses.size} O${activeSwot.opportunities.size} T${activeSwot.threats.size}",
                            style = TabularPriceStyle.copy(fontSize = 9.sp, fontWeight = FontWeight.SemiBold),
                            color = marketColors.subtleText,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                    Icon(
                        imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = if (expanded) "Collapse AI and SWOT analysis for $ticker" else "Expand AI and SWOT analysis for $ticker",
                        tint = marketColors.subtleText,
                        modifier = Modifier.size(17.dp)
                    )
                }
            }

            // Concise summary visible in default collapsed state
            Text(
                text = shortSummary,
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 10.5.sp, lineHeight = 13.5.sp),
                color = if ((aiState is AiStockUiState.Error && aiAnalysis == null) ||
                    (swotState is SwotUiState.Error && activeSwot == null)
                ) marketColors.loss else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.88f),
                maxLines = if (expanded) Int.MAX_VALUE else 2,
                overflow = TextOverflow.Ellipsis
            )

            if (isAnyLoading && !expanded) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            // Expanded view: Complete AI Company Analysis + Full SWOT Matrix
            AnimatedVisibility(
                visible = expanded,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier.padding(top = 3.dp)
                ) {
                    HorizontalDivider(
                        thickness = 0.5.dp,
                        color = marketColors.cardBorder.copy(alpha = 0.5f)
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(shape = RoundedCornerShape(5.dp), color = verdictBg) {
                            Text(
                                text = actionVerdict.label,
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp, lineHeight = 12.sp),
                                fontWeight = FontWeight.Bold,
                                color = verdictColor,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                        val confSuffix = aiAnalysis?.confidence?.takeIf { it.isNotBlank() }?.let { " • $it conf." }.orEmpty()
                        Text(
                            text = "$modeCacheNote$confSuffix",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                            color = marketColors.subtleText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    when (aiState) {
                        AiStockUiState.Idle -> {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "AI Company Analysis not generated yet.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = marketColors.subtleText,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(onClick = onRetryAi) {
                                    Text("Generate AI")
                                }
                            }
                        }
                        AiStockUiState.Loading -> {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            Text(
                                text = "Analyzing $ticker fundamentals, TS, latest news & corporate actions...",
                                style = MaterialTheme.typography.labelSmall,
                                color = marketColors.subtleText
                            )
                        }
                        is AiStockUiState.Error -> {
                            AiErrorBanner(
                                message = aiState.message,
                                onRetry = onRetryAi,
                                testTag = "portfolio_ai_error_$ticker"
                            )
                        }
                        is AiStockUiState.Success -> {
                            StockAiAnalysisPanel(
                                ticker = ticker,
                                analysis = aiState.analysis,
                                resolvedVerdict = actionVerdict,
                                expanded = true,
                                onToggleExpand = onToggleExpand,
                                showToggleIcon = false
                            )
                        }
                    }

                    if (swotState !is SwotUiState.Idle) {
                        PortfolioSwotPanel(
                            ticker = ticker,
                            swotState = swotState,
                            expanded = true,
                            onToggleExpand = onToggleExpand,
                            onRefresh = onRefreshSwot
                        )
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "SWOT Matrix not generated yet.",
                                style = MaterialTheme.typography.labelSmall,
                                color = marketColors.subtleText,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = onRefreshSwot) {
                                Text("Generate SWOT")
                            }
                        }
                    }

                    Text(
                        text = "For educational/research use only — not SEBI investment advice.",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                        color = marketColors.subtleText,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun StockAiAnalysisPanel(
    ticker: String,
    analysis: AiStockAnalysis,
    resolvedVerdict: StockActionVerdict? = null,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    showToggleIcon: Boolean = true
) {
    val marketColors = LocalMarketColors.current
    val verdict = resolvedVerdict
        ?: normalizeStockActionVerdict(analysis.action)
        ?: normalizeStockActionVerdict(analysis.stance)
        ?: StockActionVerdict.HOLD
    val (stanceColor, stanceBg) = stockActionVerdictColors(verdict, marketColors)

    Surface(
        shape = RoundedCornerShape(9.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        border = BorderStroke(0.5.dp, stanceColor.copy(alpha = 0.3f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("portfolio_ai_result_$ticker")
    ) {
        Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggleExpand),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(13.dp)
                    )
                    Surface(shape = RoundedCornerShape(5.dp), color = stanceBg) {
                        Text(
                            text = verdict.label,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                            fontWeight = FontWeight.Bold,
                            color = stanceColor,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                        )
                    }
                    if (analysis.confidence.isNotBlank()) {
                        Text(
                            text = "${analysis.confidence} confidence",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                            color = marketColors.subtleText,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
                if (showToggleIcon) {
                    Icon(
                        imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = if (expanded) "Collapse AI analysis" else "Expand AI analysis",
                        tint = marketColors.subtleText
                    )
                }
            }

            if (analysis.headline.isNotBlank()) {
                Text(
                    text = analysis.headline,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            if (analysis.reason.isNotBlank()) {
                AiSectionText("Verdict Rationale", analysis.reason)
            }
            if (analysis.risk.isNotBlank()) {
                AiSectionText("Primary Risk", analysis.risk)
            }

            if (expanded) {
                if (analysis.technicalSummary.isNotBlank()) {
                    AiSectionText("Multi-Timeframe TS Analysis", analysis.technicalSummary)
                }
                if (analysis.timeframeHighlights.isNotEmpty()) {
                    AiBulletList("Timeframe Breakdown", analysis.timeframeHighlights, MaterialTheme.colorScheme.primary)
                }
                if (analysis.fundamentalSummary.isNotBlank()) {
                    AiSectionText("Fundamental Score (FS) Deep Dive", analysis.fundamentalSummary)
                }
                if (analysis.growthDrivers.isNotEmpty()) {
                    AiBulletList("Growth & Momentum Drivers", analysis.growthDrivers, marketColors.gain)
                }
                if (analysis.keyRisks.isNotEmpty()) {
                    AiBulletList("Key Risks", analysis.keyRisks, marketColors.loss)
                }
                if (analysis.actionPlan.isNotBlank()) {
                    AiSectionText("Key Levels & Plan", analysis.actionPlan)
                }
            }
        }
    }
}

@Composable
private fun AiSectionText(title: String, body: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = LocalMarketColors.current.subtleText
        )
        Text(
            text = body,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun AiBulletList(title: String, items: List<String>, accent: Color) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = accent
        )
        items.forEach { entry ->
            Text(
                text = "• $entry",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun AiErrorBanner(
    message: String,
    onRetry: () -> Unit,
    testTag: String
) {
    val marketColors = LocalMarketColors.current
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = marketColors.lossContainer,
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = marketColors.loss,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = onRetry) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text("Retry")
            }
        }
    }
}

@Composable
private fun PortfolioMetricItem(
    label: String,
    value: String,
    valueColor: Color = MaterialTheme.colorScheme.onSurface,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.padding(end = 3.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, lineHeight = 11.sp),
            color = LocalMarketColors.current.subtleText,
            maxLines = 1,
            softWrap = false
        )
        Text(
            text = value,
            style = TabularPriceStyle.copy(fontSize = 11.sp, lineHeight = 13.sp, fontWeight = FontWeight.Bold),
            color = valueColor,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun EditHoldingDialog(
    holding: PortfolioHolding,
    onDismiss: () -> Unit,
    onSave: (quantity: Double, avgBuyPrice: Double) -> Unit
) {
    var qtyText by rememberSaveable(holding.symbol) {
        mutableStateOf(
            if (holding.quantity % 1.0 == 0.0) holding.quantity.toInt().toString()
            else holding.quantity.toString()
        )
    }
    var buyText by rememberSaveable(holding.symbol) {
        mutableStateOf(
            if (holding.avgBuyPrice > 0.0) String.format(java.util.Locale.US, "%.2f", holding.avgBuyPrice)
            else ""
        )
    }
    val parsedQty = qtyText.toDoubleOrNull()
    val parsedBuy = buyText.toDoubleOrNull()
    val isValid = parsedQty != null && parsedQty > 0.0 && parsedBuy != null && parsedBuy > 0.0

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text("Edit ${holding.symbol.substringBefore('.')} Position")
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = qtyText,
                    onValueChange = { qtyText = it },
                    label = { Text("Quantity (Shares)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("portfolio_edit_qty_input")
                )
                OutlinedTextField(
                    value = buyText,
                    onValueChange = { buyText = it },
                    label = { Text("Avg Buy Price (₹)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("portfolio_edit_price_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (isValid && parsedQty != null && parsedBuy != null) {
                        onSave(parsedQty, parsedBuy)
                    }
                },
                enabled = isValid,
                modifier = Modifier.testTag("portfolio_edit_save_button")
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
fun StockAiAnalysisCard(
    symbol: String,
    aiState: AiStockUiState,
    onAnalyze: () -> Unit,
    containerColor: Color = MaterialTheme.colorScheme.surface,
    borderColor: Color = MaterialTheme.colorScheme.outlineVariant,
    modifier: Modifier = Modifier
) {
    val marketColors = LocalMarketColors.current
    var expanded by rememberSaveable("stock_ai_card_expanded_$symbol") { mutableStateOf(false) }

    Card(
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = containerColor),
        border = BorderStroke(1.dp, borderColor),
        modifier = modifier
            .fillMaxWidth()
            .testTag("stock_ai_analysis_card_$symbol")
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "AI Technical & Fundamental Insights",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                Button(
                    onClick = onAnalyze,
                    enabled = aiState !is AiStockUiState.Loading,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier.testTag("stock_ai_analyze_button_$symbol")
                ) {
                    if (aiState is AiStockUiState.Loading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                    }
                    Text(
                        text = when (aiState) {
                            is AiStockUiState.Loading -> "Analyzing..."
                            is AiStockUiState.Success -> "Refresh AI"
                            else -> "Analyze"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            when (aiState) {
                AiStockUiState.Idle -> {
                    Text(
                        text = "Tap Analyze for an AI-generated synthesis of $symbol technical momentum, moving averages, and fundamental growth.",
                        style = MaterialTheme.typography.bodySmall,
                        color = marketColors.subtleText
                    )
                }
                AiStockUiState.Loading -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Text(
                            text = "Analyzing live indicators & fundamentals for $symbol...",
                            style = MaterialTheme.typography.bodySmall,
                            color = marketColors.subtleText
                        )
                    }
                }
                is AiStockUiState.Error -> {
                    Text(
                        text = aiState.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = marketColors.loss
                    )
                }
                is AiStockUiState.Success -> {
                    StockAiAnalysisPanel(
                        ticker = symbol,
                        analysis = aiState.analysis,
                        expanded = expanded,
                        onToggleExpand = { expanded = !expanded }
                    )
                }
            }
        }
    }
}

@Composable
private fun PortfolioReturnMetricCell(
    label: String,
    value: Double?,
    modifier: Modifier = Modifier,
    subLabel: String? = null
) {
    val marketColors = LocalMarketColors.current
    val validValue = value?.takeIf { it.isFinite() }
    val valueColor = when {
        validValue == null -> marketColors.subtleText
        validValue >= 0.0 -> marketColors.gain
        else -> marketColors.loss
    }
    Column(modifier = modifier.padding(end = 3.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, lineHeight = 11.sp),
            color = marketColors.subtleText,
            maxLines = 1,
            softWrap = false
        )
        Text(
            text = formatReturnPercent(validValue),
            style = TabularPriceStyle.copy(fontSize = 11.sp, lineHeight = 13.sp, fontWeight = FontWeight.Bold),
            color = valueColor,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
        if (!subLabel.isNullOrBlank()) {
            Text(
                text = subLabel,
                style = TabularPriceStyle.copy(fontSize = 8.sp, lineHeight = 10.sp, fontWeight = FontWeight.Medium),
                color = valueColor.copy(alpha = 0.85f),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun PortfolioShareholdingMetricCell(
    label: String,
    latestPct: Double?,
    qoqPct: Double?,
    modifier: Modifier = Modifier
) {
    val marketColors = LocalMarketColors.current
    val validLatest = latestPct?.takeIf { it.isFinite() }
    val validQoq = qoqPct?.takeIf { it.isFinite() }
    val deltaColor = when {
        validQoq == null -> marketColors.subtleText
        validQoq >= 0.0 -> marketColors.gain
        else -> marketColors.loss
    }
    Column(modifier = modifier.padding(end = 3.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp, lineHeight = 10.sp),
            color = marketColors.subtleText,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = formatHoldingPercent(validLatest),
            style = TabularPriceStyle.copy(fontSize = 10.sp, lineHeight = 12.sp, fontWeight = FontWeight.SemiBold),
            color = if (validLatest != null) MaterialTheme.colorScheme.onSurface else marketColors.subtleText,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = formatShareholdingDelta(validQoq),
            style = TabularPriceStyle.copy(fontSize = 9.sp, lineHeight = 11.sp, fontWeight = FontWeight.Bold),
            color = deltaColor,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private fun volumeGainerBandColors(
    band: VolumeGainerBand,
    hasData: Boolean,
    marketColors: MarketColors,
    neutralBg: Color
): Pair<Color, Color> {
    if (!hasData) return marketColors.subtleText to neutralBg
    return when (band) {
        VolumeGainerBand.SPIKE -> marketColors.strongGain to marketColors.gainContainer
        VolumeGainerBand.HIGH -> marketColors.gain to marketColors.gainContainer
        VolumeGainerBand.NORMAL -> marketColors.signalAmber to marketColors.signalAmberContainer
        VolumeGainerBand.LOW -> marketColors.loss to marketColors.lossContainer
    }
}

@Composable
private fun VolumeGainerHoldingBox(
    ticker: String,
    vg: VolumeGainerResult,
    fallbackVolume: Long
) {
    val marketColors = LocalMarketColors.current
    val (vgColor, vgBg) = volumeGainerBandColors(
        band = vg.band,
        hasData = vg.hasData,
        marketColors = marketColors,
        neutralBg = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
    )
    val displayVolume = vg.currentVolume.takeIf { it > 0L } ?: fallbackVolume.coerceAtLeast(0L)
    HoldingParameterBox(borderColor = marketColors.cardBorder) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.weight(1f, fill = false)
            ) {
                Text(
                    text = "Volume Gainer (VG)",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Surface(
                    shape = RoundedCornerShape(5.dp),
                    color = vgBg,
                    modifier = Modifier.testTag("portfolio_vg_badge_$ticker")
                ) {
                    Text(
                        text = if (vg.hasData) {
                            "VG ${vg.vgScore}/100 • ${vg.band.label}"
                        } else {
                            "— • N/A"
                        },
                        style = TabularPriceStyle.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                        color = vgColor,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 4.5.dp, vertical = 1.5.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = if (displayVolume > 0L) Formatters.formatVolume(displayVolume) else "—",
                style = TabularPriceStyle.copy(fontSize = 9.sp, fontWeight = FontWeight.SemiBold),
                color = marketColors.subtleText,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.testTag("portfolio_vg_vol_$ticker")
            )
        }
        Spacer(modifier = Modifier.height(5.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            PortfolioVolumeMetricCell("Prev", vg.prevChangePct, Modifier.weight(1f))
            PortfolioVolumeMetricCell("SMA 5", vg.sma5ChangePct, Modifier.weight(1f))
            PortfolioVolumeMetricCell("SMA 10", vg.sma10ChangePct, Modifier.weight(1f))
            PortfolioVolumeMetricCell("SMA 20", vg.sma20ChangePct, Modifier.weight(1f))
        }
        Spacer(modifier = Modifier.height(4.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            PortfolioVolumeMetricCell("SMA 30", vg.sma30ChangePct, Modifier.weight(1f))
            PortfolioVolumeMetricCell("SMA 50", vg.sma50ChangePct, Modifier.weight(1f))
            PortfolioVolumeMetricCell("SMA 100", vg.sma100ChangePct, Modifier.weight(1f))
            PortfolioVolumeMetricCell("SMA 200", vg.sma200ChangePct, Modifier.weight(1f))
        }
    }
}

@Composable
private fun PortfolioVolumeMetricCell(
    label: String,
    value: Double?,
    modifier: Modifier = Modifier
) {
    val marketColors = LocalMarketColors.current
    val validValue = value?.takeIf { it.isFinite() }
    val valueColor = when {
        validValue == null -> marketColors.subtleText
        validValue > 0.0 -> marketColors.gain
        validValue < 0.0 -> marketColors.loss
        else -> marketColors.subtleText
    }
    PortfolioMetricItem(
        label = label,
        value = VolumeGainerEngine.formatCompactPercent(validValue),
        valueColor = valueColor,
        modifier = modifier
    )
}
