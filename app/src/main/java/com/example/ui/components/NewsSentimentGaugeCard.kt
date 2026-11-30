package com.example.ui.components

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Newspaper
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.model.NewsHeadlineSentiment
import com.example.domain.model.NewsSentimentUiState
import com.example.domain.model.OverallNewsSentiment
import com.example.domain.model.StockNewsHeadline
import com.example.domain.model.StockNewsSentimentSummary
import com.example.ui.theme.LocalMarketColors
import com.example.ui.theme.TabularPriceStyle
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

@Composable
fun NewsSentimentGaugeCard(
    state: NewsSentimentUiState,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.surface,
    borderColor: Color = LocalMarketColors.current.cardBorder
) {
    val marketColors = LocalMarketColors.current
    var showAllHeadlines by rememberSaveable { mutableStateOf(false) }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
        modifier = modifier
            .fillMaxWidth()
            .testTag("news_sentiment_card")
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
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
                        imageVector = Icons.Rounded.Newspaper,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "News Sentiment Gauge",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (state is NewsSentimentUiState.Success) {
                        val (verdictColor, verdictBg) = overallVerdictColors(state.summary.verdict, marketColors)
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = verdictBg,
                            modifier = Modifier.testTag("news_sentiment_verdict")
                        ) {
                            Text(
                                text = state.summary.verdict.label,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = verdictColor,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                            )
                        }
                    }

                    IconButton(
                        onClick = onRefresh,
                        enabled = state !is NewsSentimentUiState.Loading,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .size(36.dp)
                            .testTag("news_sentiment_refresh_button")
                    ) {
                        if (state is NewsSentimentUiState.Loading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(15.dp),
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Refresh news sentiment",
                                tint = marketColors.subtleText,
                                modifier = Modifier.size(17.dp)
                            )
                        }
                    }
                }
            }

            when (state) {
                NewsSentimentUiState.Idle,
                NewsSentimentUiState.Loading -> {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    Text(
                        text = "Aggregating live market headlines for sentiment...",
                        style = MaterialTheme.typography.labelSmall,
                        color = marketColors.subtleText
                    )
                }

                is NewsSentimentUiState.Empty -> {
                    Text(
                        text = state.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = marketColors.subtleText,
                        modifier = Modifier.testTag("news_sentiment_empty")
                    )
                }

                is NewsSentimentUiState.Error -> {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = marketColors.lossContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("news_sentiment_error")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = state.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = marketColors.loss,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(
                                onClick = onRefresh,
                                modifier = Modifier.testTag("news_sentiment_retry_button")
                            ) {
                                Text("Retry")
                            }
                        }
                    }
                }

                is NewsSentimentUiState.Success -> {
                    val summary = state.summary
                    SentimentArcGauge(
                        summary = summary,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("news_sentiment_gauge")
                    )

                    SentimentDistributionRow(summary = summary)

                    HorizontalDivider(color = borderColor.copy(alpha = 0.5f))

                    val visibleHeadlines = if (showAllHeadlines) {
                        summary.headlines
                    } else {
                        summary.headlines.take(4)
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        visibleHeadlines.forEachIndexed { idx, headline ->
                            if (idx > 0) {
                                HorizontalDivider(color = borderColor.copy(alpha = 0.28f))
                            }
                            HeadlineSentimentRow(headline = headline)
                        }
                    }

                    if (summary.headlines.size > 4) {
                        TextButton(
                            onClick = { showAllHeadlines = !showAllHeadlines },
                            modifier = Modifier
                                .align(Alignment.End)
                                .testTag("news_sentiment_toggle_all_button")
                        ) {
                            Text(
                                text = if (showAllHeadlines) {
                                    "Show fewer headlines"
                                } else {
                                    "Show all ${summary.headlines.size} headlines"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SentimentArcGauge(
    summary: StockNewsSentimentSummary,
    modifier: Modifier = Modifier
) {
    val marketColors = LocalMarketColors.current
    val animatedScore by animateFloatAsState(
        targetValue = summary.score0To100.coerceIn(0, 100).toFloat(),
        animationSpec = tween(durationMillis = 450),
        label = "sentimentGaugeScore"
    )
    val (verdictColor, _) = overallVerdictColors(summary.verdict, marketColors)
    val bearishColor = marketColors.loss
    val neutralColor = marketColors.signalAmber
    val bullishColor = marketColors.gain
    val trackBg = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
    val needleColor = MaterialTheme.colorScheme.onSurface

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            contentAlignment = Alignment.BottomCenter,
            modifier = Modifier
                .fillMaxWidth()
                .height(114.dp)
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(108.dp)
            ) {
                val strokeWidth = min(size.width, size.height * 2f) * 0.11f
                val diameter = min(size.width - strokeWidth * 2f, (size.height - strokeWidth) * 1.85f)
                    .coerceAtLeast(60f)
                val radius = diameter / 2f
                val centerX = size.width / 2f
                val centerY = size.height - strokeWidth * 0.55f
                val arcTopLeft = Offset(centerX - radius, centerY - radius)
                val arcSize = Size(diameter, diameter)

                // Track background
                drawArc(
                    color = trackBg,
                    startAngle = 180f,
                    sweepAngle = 180f,
                    useCenter = false,
                    topLeft = arcTopLeft,
                    size = arcSize,
                    style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                )

                // Bearish zone (0..40 -> 72 degrees)
                drawArc(
                    color = bearishColor,
                    startAngle = 180f,
                    sweepAngle = 69f,
                    useCenter = false,
                    topLeft = arcTopLeft,
                    size = arcSize,
                    style = Stroke(width = strokeWidth, cap = StrokeCap.Butt)
                )

                // Neutral zone (40..60 -> 36 degrees)
                drawArc(
                    color = neutralColor,
                    startAngle = 252f,
                    sweepAngle = 36f,
                    useCenter = false,
                    topLeft = arcTopLeft,
                    size = arcSize,
                    style = Stroke(width = strokeWidth, cap = StrokeCap.Butt)
                )

                // Bullish zone (60..100 -> 72 degrees)
                drawArc(
                    color = bullishColor,
                    startAngle = 291f,
                    sweepAngle = 69f,
                    useCenter = false,
                    topLeft = arcTopLeft,
                    size = arcSize,
                    style = Stroke(width = strokeWidth, cap = StrokeCap.Butt)
                )

                // Needle position (180° left bearish -> 360° right bullish)
                val fraction = (animatedScore / 100f).coerceIn(0f, 1f)
                val angleRad = Math.toRadians((180.0 + fraction * 180.0))
                val needleLen = (radius - strokeWidth * 0.72f).coerceAtLeast(18f)
                val tipX = centerX + (needleLen * cos(angleRad)).toFloat()
                val tipY = centerY + (needleLen * sin(angleRad)).toFloat()

                drawLine(
                    color = needleColor,
                    start = Offset(centerX, centerY),
                    end = Offset(tipX, tipY),
                    strokeWidth = (strokeWidth * 0.24f).coerceAtLeast(3.5f),
                    cap = StrokeCap.Round
                )
                drawCircle(
                    color = needleColor,
                    radius = (strokeWidth * 0.36f).coerceAtLeast(5f),
                    center = Offset(centerX, centerY)
                )
                drawCircle(
                    color = verdictColor,
                    radius = (strokeWidth * 0.18f).coerceAtLeast(2.5f),
                    center = Offset(centerX, centerY)
                )
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(bottom = 14.dp)
            ) {
                Text(
                    text = "${summary.score0To100}/100",
                    style = TabularPriceStyle.copy(fontSize = 18.sp, fontWeight = FontWeight.ExtraBold),
                    color = verdictColor
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "Bearish",
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
                color = bearishColor
            )
            Text(
                text = "${summary.totalHeadlines} headlines analyzed",
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                color = marketColors.subtleText
            )
            Text(
                text = "Bullish",
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
                color = bullishColor
            )
        }
    }
}

@Composable
private fun SentimentDistributionRow(summary: StockNewsSentimentSummary) {
    val marketColors = LocalMarketColors.current
    val total = summary.totalHeadlines.coerceAtLeast(1).toFloat()
    val bullWeight = (summary.bullishCount / total).coerceAtLeast(0f)
    val neutWeight = (summary.neutralCount / total).coerceAtLeast(0f)
    val bearWeight = (summary.bearishCount / total).coerceAtLeast(0f)

    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
        ) {
            if (bullWeight > 0f) {
                Box(
                    modifier = Modifier
                        .weight(bullWeight)
                        .height(6.dp)
                        .background(marketColors.gain)
                )
            }
            if (neutWeight > 0f) {
                Box(
                    modifier = Modifier
                        .weight(neutWeight)
                        .height(6.dp)
                        .background(marketColors.signalAmber)
                )
            }
            if (bearWeight > 0f) {
                Box(
                    modifier = Modifier
                        .weight(bearWeight)
                        .height(6.dp)
                        .background(marketColors.loss)
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            CountChip(label = "Bullish", count = summary.bullishCount, color = marketColors.gain)
            CountChip(label = "Neutral", count = summary.neutralCount, color = marketColors.signalAmber)
            CountChip(label = "Bearish", count = summary.bearishCount, color = marketColors.loss)
        }
    }
}

@Composable
private fun CountChip(label: String, count: Int, color: Color) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(color)
        )
        Text(
            text = "$label $count",
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold),
            color = color
        )
    }
}

@Composable
private fun HeadlineSentimentRow(headline: StockNewsHeadline) {
    val marketColors = LocalMarketColors.current
    val uriHandler = LocalUriHandler.current
    val (badgeColor, badgeBg) = when (headline.sentiment) {
        NewsHeadlineSentiment.BULLISH -> marketColors.gain to marketColors.gainContainer
        NewsHeadlineSentiment.BEARISH -> marketColors.loss to marketColors.lossContainer
        NewsHeadlineSentiment.NEUTRAL -> marketColors.signalAmber to marketColors.signalAmberContainer
    }
    val hasValidUrl = headline.link.startsWith("http://", ignoreCase = true) ||
        headline.link.startsWith("https://", ignoreCase = true)
    val nowMs = System.currentTimeMillis()
    val ageMs = if (headline.publishedAtMillis > 0L) (nowMs - headline.publishedAtMillis).coerceAtLeast(0L) else Long.MAX_VALUE
    val isVeryRecent = ageMs <= 24L * 3_600L * 1000L
    val timeLabel = if (headline.publishedAtMillis > 0L) {
        formatRelativeNewsTime(headline.publishedAtMillis, nowMs)
    } else {
        headline.sourceFeed
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .then(
                if (hasValidUrl) {
                    Modifier.clickable {
                        runCatching { uriHandler.openUri(headline.link) }
                    }
                } else {
                    Modifier
                }
            )
            .padding(vertical = 3.dp, horizontal = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Top
    ) {
        Surface(
            shape = RoundedCornerShape(5.dp),
            color = badgeBg,
            modifier = Modifier.padding(top = 2.dp)
        ) {
            Text(
                text = headline.sentiment.label.uppercase(),
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 8.5.sp,
                    fontWeight = FontWeight.Bold
                ),
                color = badgeColor,
                modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
            )
        }

        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = headline.title,
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp, fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Text(
                    text = headline.publisher,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                    color = marketColors.subtleText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Text(
                    text = "• $timeLabel",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 9.5.sp,
                        fontWeight = if (isVeryRecent) FontWeight.SemiBold else FontWeight.Normal
                    ),
                    color = if (isVeryRecent) MaterialTheme.colorScheme.primary else marketColors.subtleText,
                    maxLines = 1
                )
                if (hasValidUrl) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                        contentDescription = "Open article",
                        tint = marketColors.subtleText,
                        modifier = Modifier.size(11.dp)
                    )
                }
            }
        }
    }
}

internal fun formatRelativeNewsTime(publishedAtMillis: Long, nowMillis: Long = System.currentTimeMillis()): String {
    if (publishedAtMillis <= 0L) return ""
    val diffMs = (nowMillis - publishedAtMillis).coerceAtLeast(0L)
    val minutes = diffMs / 60_000L
    val hours = diffMs / 3_600_000L
    val days = diffMs / 86_400_000L
    return when {
        minutes < 2L -> "Just now"
        minutes < 60L -> "${minutes}m ago"
        hours < 24L -> "${hours}h ago"
        days < 7L -> "${days}d ago"
        else -> SimpleDateFormat("dd MMM", Locale.US).apply {
            timeZone = com.example.util.MarketHoursUtil.IST_TIME_ZONE
        }.format(Date(publishedAtMillis))
    }
}

private fun overallVerdictColors(
    verdict: OverallNewsSentiment,
    marketColors: com.example.ui.theme.MarketColors
): Pair<Color, Color> {
    return when (verdict) {
        OverallNewsSentiment.STRONG_BULLISH,
        OverallNewsSentiment.BULLISH -> marketColors.gain to marketColors.gainContainer
        OverallNewsSentiment.STRONG_BEARISH,
        OverallNewsSentiment.BEARISH -> marketColors.loss to marketColors.lossContainer
        OverallNewsSentiment.NEUTRAL -> marketColors.signalAmber to marketColors.signalAmberContainer
    }
}
