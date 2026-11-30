package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.TrendingDown
import androidx.compose.material.icons.automirrored.rounded.TrendingFlat
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.model.IntradayStock
import com.example.domain.model.ScoreRating
import com.example.ui.theme.LocalMarketColors
import com.example.ui.theme.TabularPriceStyle
import kotlin.math.roundToInt

enum class MarketTrendSentiment(val label: String) {
    STRONG_BULLISH("Strong Bullish"),
    BULLISH("Bullish"),
    NEUTRAL("Neutral"),
    BEARISH("Bearish"),
    STRONG_BEARISH("Strong Bearish")
}

data class MarketSentimentSummary(
    val sentiment: MarketTrendSentiment,
    val score: Int,
    val advancingCount: Int,
    val decliningCount: Int,
    val totalCount: Int,
    val advancePercent: Int,
    val avgChangePercent: Double,
    val bullishTechnicalPercent: Int
)

fun computeMarketSentimentSummary(stocks: List<IntradayStock>): MarketSentimentSummary {
    if (stocks.isEmpty()) {
        return MarketSentimentSummary(
            sentiment = MarketTrendSentiment.NEUTRAL,
            score = 50,
            advancingCount = 0,
            decliningCount = 0,
            totalCount = 0,
            advancePercent = 50,
            avgChangePercent = 0.0,
            bullishTechnicalPercent = 50
        )
    }

    var advancing = 0
    var declining = 0
    var bullishTech = 0
    var changeSum = 0.0
    var finiteChanges = 0

    for (i in stocks.indices) {
        val stock = stocks[i]
        when {
            stock.change > 0.0 -> advancing++
            stock.change < 0.0 -> declining++
        }
        val rating = stock.technicals.technicalRating
        if (rating == ScoreRating.STRONG_BUY || rating == ScoreRating.BUY) {
            bullishTech++
        }
        if (stock.changePercent.isFinite()) {
            changeSum += stock.changePercent
            finiteChanges++
        }
    }

    val total = stocks.size
    val activeMoves = advancing + declining
    val advanceRatio = if (activeMoves > 0) (advancing.toDouble() / activeMoves) * 100.0 else 50.0
    val bullishTechRatio = (bullishTech.toDouble() / total) * 100.0
    val avgChange = if (finiteChanges > 0) changeSum / finiteChanges else 0.0
    // Map avg intraday change [-2%, +2%] into [0, 100] momentum component
    val momentumComponent = (((avgChange + 2.0) / 4.0) * 100.0).coerceIn(0.0, 100.0)

    val composite = (0.60 * advanceRatio + 0.25 * bullishTechRatio + 0.15 * momentumComponent)
        .roundToInt()
        .coerceIn(0, 100)

    val verdict = when {
        composite >= 65 -> MarketTrendSentiment.STRONG_BULLISH
        composite >= 55 -> MarketTrendSentiment.BULLISH
        composite <= 35 -> MarketTrendSentiment.STRONG_BEARISH
        composite <= 44 -> MarketTrendSentiment.BEARISH
        else -> MarketTrendSentiment.NEUTRAL
    }

    return MarketSentimentSummary(
        sentiment = verdict,
        score = composite,
        advancingCount = advancing,
        decliningCount = declining,
        totalCount = total,
        advancePercent = advanceRatio.roundToInt().coerceIn(0, 100),
        avgChangePercent = avgChange,
        bullishTechnicalPercent = bullishTechRatio.roundToInt().coerceIn(0, 100)
    )
}

@Composable
fun DashboardMarketSentimentBar(
    stocks: List<IntradayStock>,
    modifier: Modifier = Modifier
) {
    if (stocks.isEmpty()) return

    val marketColors = LocalMarketColors.current
    val summary = remember(stocks) { computeMarketSentimentSummary(stocks) }

    val (accentColor, badgeBg, trendIcon) = when (summary.sentiment) {
        MarketTrendSentiment.STRONG_BULLISH,
        MarketTrendSentiment.BULLISH -> Triple(
            marketColors.gain,
            marketColors.gainContainer,
            Icons.AutoMirrored.Rounded.TrendingUp
        )
        MarketTrendSentiment.STRONG_BEARISH,
        MarketTrendSentiment.BEARISH -> Triple(
            marketColors.loss,
            marketColors.lossContainer,
            Icons.AutoMirrored.Rounded.TrendingDown
        )
        MarketTrendSentiment.NEUTRAL -> Triple(
            marketColors.signalAmber,
            marketColors.signalAmberContainer,
            Icons.AutoMirrored.Rounded.TrendingFlat
        )
    }

    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, marketColors.cardBorder),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp)
            .testTag("dashboard_sentiment_widget")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(5.dp),
                color = badgeBg
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                ) {
                    Icon(
                        imageVector = trendIcon,
                        contentDescription = "Market trend ${summary.sentiment.label}",
                        tint = accentColor,
                        modifier = Modifier.size(11.dp)
                    )
                    Text(
                        text = "${summary.sentiment.label} ${summary.score}%",
                        style = TabularPriceStyle.copy(
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        color = accentColor,
                        maxLines = 1,
                        modifier = Modifier.testTag("dashboard_sentiment_label")
                    )
                }
            }

            // Ultra-compact two-tone market breadth bar (green bullish vs red bearish)
            val gainWeight = (summary.advancePercent / 100f).coerceIn(0.05f, 0.95f)
            Row(
                modifier = Modifier
                    .weight(1f)
                    .height(4.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(marketColors.loss.copy(alpha = 0.35f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .weight(gainWeight)
                        .background(marketColors.gain)
                )
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .weight((1f - gainWeight).coerceAtLeast(0.05f))
                        .background(marketColors.loss)
                )
            }

            Text(
                text = "Adv ${summary.advancePercent}% • Avg ${Formatters.formatSignedPercent(summary.avgChangePercent)}",
                style = TabularPriceStyle.copy(
                    fontSize = 9.sp,
                    fontWeight = FontWeight.SemiBold
                ),
                color = marketColors.subtleText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag("dashboard_sentiment_metrics")
            )
        }
    }
}
