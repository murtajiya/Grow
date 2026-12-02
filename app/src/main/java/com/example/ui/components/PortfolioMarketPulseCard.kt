package com.example.ui.components

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Newspaper
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.remote.HeldStockQueryItem
import com.example.data.remote.PortfolioNewsRepository
import com.example.data.remote.PortfolioPulseArticle
import com.example.ui.theme.LocalMarketColors
import com.example.ui.viewmodel.PortfolioHoldingUi

/**
 * Compact, collapsible "Market Pulse" card inside the Portfolio tab that fetches real-time
 * financial news headlines exclusively for the user's currently held portfolio stocks via
 * Google News RSS asynchronously in the background.
 */
@Composable
fun PortfolioMarketPulseCard(
    holdings: List<PortfolioHoldingUi>,
    modifier: Modifier = Modifier
) {
    if (holdings.isEmpty()) return

    val context = LocalContext.current
    val marketColors = LocalMarketColors.current
    var expanded by rememberSaveable { mutableStateOf(false) }
    var refreshNonce by remember { mutableIntStateOf(0) }
    var isLoading by remember { mutableStateOf(false) }
    var articles by remember { mutableStateOf<List<PortfolioPulseArticle>>(emptyList()) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val heldQueryItems = remember(holdings) {
        holdings.map { item ->
            val ticker = item.stock?.metadata?.ticker?.takeIf { it.isNotBlank() }
                ?: item.holding.symbol.substringBefore('.')
            val companyName = item.stock?.metadata?.companyName
                ?.takeIf { it.isNotBlank() }
                ?: ticker
            HeldStockQueryItem(ticker = ticker, companyName = companyName)
        }.distinctBy { it.ticker.uppercase() }
    }
    val queryKey = remember(heldQueryItems) {
        heldQueryItems.map { it.ticker.uppercase() }.sorted().joinToString(",")
    }

    LaunchedEffect(queryKey, refreshNonce) {
        if (heldQueryItems.isEmpty()) {
            articles = emptyList()
            errorMessage = null
            return@LaunchedEffect
        }
        isLoading = true
        errorMessage = null
        val force = refreshNonce > 0
        val result = PortfolioNewsRepository.fetchHeldStocksNews(
            heldStocks = heldQueryItems,
            forceRefresh = force
        )
        result
            .onSuccess { fetched ->
                articles = fetched
                errorMessage = null
            }
            .onFailure { err ->
                if (articles.isEmpty()) {
                    errorMessage = err.message ?: "Unable to load live headlines"
                }
            }
        isLoading = false
    }

    Card(
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, marketColors.cardBorder),
        modifier = modifier
            .fillMaxWidth()
            .testTag("portfolio_market_pulse_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
                    .testTag("market_pulse_header_toggle"),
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
                        contentDescription = "Market Pulse",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "Market Pulse",
                        style = MaterialTheme.typography.titleSmall.copy(fontSize = 13.sp),
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                    ) {
                        Text(
                            text = if (articles.isNotEmpty()) "${articles.size} Live" else "Held Stocks",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    if (isLoading) {
                        CircularProgressIndicator(
                            strokeWidth = 1.8.dp,
                            modifier = Modifier
                                .padding(horizontal = 6.dp)
                                .size(14.dp)
                        )
                    } else {
                        IconButton(
                            onClick = { refreshNonce++ },
                            modifier = Modifier
                                .size(30.dp)
                                .testTag("market_pulse_refresh_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Refresh Market Pulse news",
                                tint = marketColors.subtleText,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    }
                    IconButton(
                        onClick = { expanded = !expanded },
                        modifier = Modifier
                            .size(30.dp)
                            .testTag("market_pulse_collapse_button")
                    ) {
                        Icon(
                            imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = if (expanded) "Collapse Market Pulse" else "Expand Market Pulse",
                            tint = marketColors.subtleText,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    when {
                        isLoading && articles.isEmpty() -> {
                            Text(
                                text = "Fetching live headlines for your held stocks...",
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                                color = marketColors.subtleText,
                                modifier = Modifier.padding(vertical = 4.dp)
                            )
                        }

                        !errorMessage.isNullOrBlank() && articles.isEmpty() -> {
                            Text(
                                text = "Live headlines temporarily unavailable. Tap refresh to retry.",
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                                color = marketColors.subtleText,
                                modifier = Modifier.padding(vertical = 4.dp)
                            )
                        }

                        articles.isEmpty() -> {
                            Text(
                                text = "No recent 48-hour NSE headlines found for your held stocks.",
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                                color = marketColors.subtleText,
                                modifier = Modifier.padding(vertical = 4.dp)
                            )
                        }

                        else -> {
                            val visibleArticles = remember(articles) { articles.take(6) }
                            visibleArticles.forEachIndexed { index, article ->
                                if (index > 0) {
                                    HorizontalDivider(
                                        thickness = 0.5.dp,
                                        color = marketColors.cardBorder.copy(alpha = 0.6f)
                                    )
                                }
                                MarketPulseArticleRow(
                                    article = article,
                                    onClick = {
                                        val safeUrl = article.url.trim()
                                        if (safeUrl.startsWith("https://", ignoreCase = true)) {
                                            runCatching {
                                                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(safeUrl)).apply {
                                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                }
                                                context.startActivity(intent)
                                            }
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MarketPulseArticleRow(
    article: PortfolioPulseArticle,
    onClick: () -> Unit
) {
    val marketColors = LocalMarketColors.current

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp)
            .testTag("market_pulse_article_${article.matchedTicker}"),
        verticalArrangement = Arrangement.spacedBy(3.dp)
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
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer
                ) {
                    Text(
                        text = article.matchedTicker,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.5.dp)
                    )
                }
                Text(
                    text = article.publisher,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = marketColors.subtleText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = article.relativeTimeLabel,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = marketColors.subtleText,
                    maxLines = 1
                )
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                    contentDescription = "Open article",
                    tint = marketColors.subtleText,
                    modifier = Modifier.size(11.dp)
                )
            }
        }
        Spacer(modifier = Modifier.height(0.dp))
        Text(
            text = article.title,
            style = MaterialTheme.typography.bodySmall.copy(
                fontSize = 11.5.sp,
                lineHeight = 15.5.sp
            ),
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}
