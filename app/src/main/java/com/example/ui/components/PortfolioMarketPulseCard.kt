package com.example.ui.components

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Newspaper
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.remote.HeldStockQueryItem
import com.example.data.remote.PortfolioPulseArticle
import com.example.data.remote.StockCorporateEvent
import com.example.data.remote.StockEventType
import com.example.data.repository.NewsHub
import com.example.ui.theme.LocalMarketColors
import com.example.ui.theme.MarketColors
import com.example.ui.viewmodel.PortfolioHoldingUi
import java.util.Locale

private enum class MarketPulseFilter(val label: String) {
    ALL("All"),
    NEWS("News"),
    EVENTS("Events")
}

private sealed class PulseFeedEntry(val key: String) {
    data class NewsEntry(val article: PortfolioPulseArticle) : PulseFeedEntry("news_${article.id}")
    data class EventEntry(val event: StockCorporateEvent) : PulseFeedEntry("event_${event.id}")
}

/**
 * Shared "Market Pulse" news & corporate events feed backed by [NewsHub] so identical live
 * headlines, corporate events, timestamps, and refresh state appear across tabs with zero
 * duplicate network calls. Supports both compact card mode and full-height tab mode ([isFullTab] = true).
 */
@Composable
fun PortfolioMarketPulseCard(
    holdings: List<PortfolioHoldingUi>,
    modifier: Modifier = Modifier,
    watchlistSymbols: Set<String> = emptySet(),
    defaultExpanded: Boolean = false,
    isFullTab: Boolean = false
) {
    if (holdings.isEmpty() && watchlistSymbols.isEmpty()) return

    val context = LocalContext.current
    val marketColors = LocalMarketColors.current
    val newsState by NewsHub.state.collectAsStateWithLifecycle()

    var expanded by rememberSaveable("market_pulse_expanded_$isFullTab") {
        mutableStateOf(defaultExpanded || isFullTab)
    }
    var activeFilter by rememberSaveable("market_pulse_filter") {
        mutableStateOf(MarketPulseFilter.ALL)
    }
    var refreshNonce by remember { mutableIntStateOf(0) }

    val heldQueryItems = remember(holdings) {
        holdings.map { item ->
            val ticker = item.stock?.metadata?.ticker?.takeIf { it.isNotBlank() }
                ?: item.holding.symbol.substringBefore('.')
            val companyName = item.stock?.metadata?.companyName
                ?.takeIf { it.isNotBlank() }
                ?: ticker
            HeldStockQueryItem(ticker = ticker, companyName = companyName)
        }.distinctBy { it.ticker.uppercase(Locale.US) }
    }
    val eventSymbols = remember(holdings, watchlistSymbols) {
        buildList {
            holdings.forEach { item ->
                val sym = item.stock?.metadata?.symbol?.takeIf { it.isNotBlank() }
                    ?: item.holding.symbol
                add(sym)
            }
            watchlistSymbols.forEach { add(it) }
        }.distinctBy { it.substringBefore('.').uppercase(Locale.US) }
    }

    val newsQueryKey = remember(heldQueryItems) {
        heldQueryItems.map { it.ticker.uppercase(Locale.US) }.sorted().joinToString(",")
    }
    val eventsQueryKey = remember(eventSymbols) {
        eventSymbols.map { it.substringBefore('.').uppercase(Locale.US) }.sorted().joinToString(",")
    }

    LaunchedEffect(newsQueryKey, refreshNonce) {
        if (heldQueryItems.isNotEmpty()) {
            NewsHub.refreshIfNeeded(
                heldStocks = heldQueryItems,
                forceRefresh = refreshNonce > 0
            )
        }
    }

    LaunchedEffect(eventsQueryKey, refreshNonce) {
        if (eventSymbols.isNotEmpty()) {
            NewsHub.refreshEventsIfNeeded(
                symbols = eventSymbols,
                forceRefresh = refreshNonce > 0
            )
        }
    }

    val openArticle: (PortfolioPulseArticle) -> Unit = remember(context) {
        { article ->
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
    }

    val articles = newsState.articles
    val events = newsState.events
    val isLoadingAny = when (activeFilter) {
        MarketPulseFilter.ALL -> newsState.isLoading || newsState.isLoadingEvents
        MarketPulseFilter.NEWS -> newsState.isLoading
        MarketPulseFilter.EVENTS -> newsState.isLoadingEvents
    }
    val lastUpdatedMs = when (activeFilter) {
        MarketPulseFilter.ALL -> maxOf(newsState.lastUpdatedMillis, newsState.eventsLastUpdatedMillis)
        MarketPulseFilter.NEWS -> newsState.lastUpdatedMillis
        MarketPulseFilter.EVENTS -> newsState.eventsLastUpdatedMillis
    }
    val updatedLabel = remember(lastUpdatedMs, articles.size, events.size) {
        NewsHub.formatUpdatedLabel(lastUpdatedMs)
    }

    val feedEntries = remember(activeFilter, articles, events) {
        when (activeFilter) {
            MarketPulseFilter.NEWS -> articles.map { PulseFeedEntry.NewsEntry(it) }
            MarketPulseFilter.EVENTS -> events.map { PulseFeedEntry.EventEntry(it) }
            MarketPulseFilter.ALL -> {
                val upcomingEvents = events.filter { it.isUpcoming }.map { PulseFeedEntry.EventEntry(it) }
                val newsItems = articles.map { PulseFeedEntry.NewsEntry(it) }
                val pastEvents = events.filter { !it.isUpcoming }.map { PulseFeedEntry.EventEntry(it) }
                upcomingEvents + newsItems + pastEvents
            }
        }
    }

    val badgeText = when (activeFilter) {
        MarketPulseFilter.ALL -> {
            val total = articles.size + events.size
            if (total > 0) "$total Live" else "Held + Watch"
        }
        MarketPulseFilter.NEWS -> if (articles.isNotEmpty()) "${articles.size} News" else "News"
        MarketPulseFilter.EVENTS -> if (events.isNotEmpty()) "${events.size} Events" else "Events"
    }

    val emptyMessage = when (activeFilter) {
        MarketPulseFilter.NEWS -> if (!newsState.errorMessage.isNullOrBlank()) {
            "Live headlines temporarily unavailable. Tap refresh to retry."
        } else {
            "No recent 48-hour NSE headlines found for your held stocks."
        }
        MarketPulseFilter.EVENTS -> if (!newsState.eventsErrorMessage.isNullOrBlank()) {
            "Corporate events temporarily unavailable. Tap refresh to retry."
        } else {
            "No upcoming or recent corporate events found for your portfolio or watchlist."
        }
        MarketPulseFilter.ALL -> "No recent headlines or corporate events found. Tap refresh to retry."
    }

    if (isFullTab) {
        Column(
            modifier = modifier
                .fillMaxSize()
                .padding(horizontal = 8.dp, vertical = 2.dp)
                .testTag("portfolio_market_pulse_tab")
        ) {
            Card(
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, marketColors.cardBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    MarketPulseHeaderRow(
                        badgeText = badgeText,
                        updatedLabel = updatedLabel,
                        isLoading = isLoadingAny,
                        showCollapse = false,
                        expanded = true,
                        onToggleExpand = {},
                        onRefresh = { refreshNonce++ }
                    )
                    PulseFilterStrip(
                        activeFilter = activeFilter,
                        newsCount = articles.size,
                        eventsCount = events.size,
                        onSelectFilter = { activeFilter = it },
                        modifier = Modifier.padding(start = 10.dp, end = 10.dp, bottom = 7.dp)
                    )
                    HorizontalDivider(
                        thickness = 0.75.dp,
                        color = marketColors.cardBorder.copy(alpha = 0.7f)
                    )
                    when {
                        isLoadingAny && feedEntries.isEmpty() -> {
                            Text(
                                text = when (activeFilter) {
                                    MarketPulseFilter.EVENTS -> "Fetching corporate actions & calendar events..."
                                    MarketPulseFilter.NEWS -> "Fetching live headlines for your held stocks..."
                                    MarketPulseFilter.ALL -> "Fetching live news and corporate events..."
                                },
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
                                color = marketColors.subtleText,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 14.dp)
                            )
                        }
                        feedEntries.isEmpty() -> {
                            Text(
                                text = emptyMessage,
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
                                color = marketColors.subtleText,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 14.dp)
                            )
                        }
                        else -> {
                            LazyColumn(
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("market_pulse_full_list")
                            ) {
                                itemsIndexed(
                                    items = feedEntries,
                                    key = { _, entry -> entry.key },
                                    contentType = { _, entry ->
                                        when (entry) {
                                            is PulseFeedEntry.NewsEntry -> "pulse_news"
                                            is PulseFeedEntry.EventEntry -> "pulse_event"
                                        }
                                    }
                                ) { index, entry ->
                                    if (index > 0) {
                                        HorizontalDivider(
                                            thickness = 0.5.dp,
                                            color = marketColors.cardBorder.copy(alpha = 0.6f)
                                        )
                                    }
                                    when (entry) {
                                        is PulseFeedEntry.NewsEntry -> MarketPulseArticleRow(
                                            article = entry.article,
                                            onClick = { openArticle(entry.article) }
                                        )
                                        is PulseFeedEntry.EventEntry -> MarketPulseEventRow(
                                            event = entry.event,
                                            marketColors = marketColors
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        return
    }

    Card(
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, marketColors.cardBorder),
        modifier = modifier
            .fillMaxWidth()
            .testTag("portfolio_market_pulse_card")
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            MarketPulseHeaderRow(
                badgeText = badgeText,
                updatedLabel = updatedLabel,
                isLoading = isLoadingAny,
                showCollapse = true,
                expanded = expanded,
                onToggleExpand = { expanded = !expanded },
                onRefresh = { refreshNonce++ }
            )

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 10.dp, end = 10.dp, bottom = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    PulseFilterStrip(
                        activeFilter = activeFilter,
                        newsCount = articles.size,
                        eventsCount = events.size,
                        onSelectFilter = { activeFilter = it },
                        modifier = Modifier.padding(bottom = 2.dp)
                    )
                    when {
                        isLoadingAny && feedEntries.isEmpty() -> {
                            Text(
                                text = "Fetching live headlines and events...",
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                                color = marketColors.subtleText,
                                modifier = Modifier.padding(vertical = 4.dp)
                            )
                        }
                        feedEntries.isEmpty() -> {
                            Text(
                                text = emptyMessage,
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                                color = marketColors.subtleText,
                                modifier = Modifier.padding(vertical = 4.dp)
                            )
                        }
                        else -> {
                            val visible = remember(feedEntries) { feedEntries.take(8) }
                            visible.forEachIndexed { index, entry ->
                                if (index > 0) {
                                    HorizontalDivider(
                                        thickness = 0.5.dp,
                                        color = marketColors.cardBorder.copy(alpha = 0.6f)
                                    )
                                }
                                when (entry) {
                                    is PulseFeedEntry.NewsEntry -> MarketPulseArticleRow(
                                        article = entry.article,
                                        onClick = { openArticle(entry.article) }
                                    )
                                    is PulseFeedEntry.EventEntry -> MarketPulseEventRow(
                                        event = entry.event,
                                        marketColors = marketColors
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PulseFilterStrip(
    activeFilter: MarketPulseFilter,
    newsCount: Int,
    eventsCount: Int,
    onSelectFilter: (MarketPulseFilter) -> Unit,
    modifier: Modifier = Modifier
) {
    val marketColors = LocalMarketColors.current
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        border = BorderStroke(0.75.dp, marketColors.cardBorder),
        modifier = modifier
            .fillMaxWidth()
            .testTag("market_pulse_filter_strip")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(2.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            MarketPulseFilter.entries.forEach { filter ->
                val isSelected = activeFilter == filter
                val label = when (filter) {
                    MarketPulseFilter.ALL -> "All (${newsCount + eventsCount})"
                    MarketPulseFilter.NEWS -> "News ($newsCount)"
                    MarketPulseFilter.EVENTS -> "Events ($eventsCount)"
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .weight(1f)
                        .height(28.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(
                            if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent
                        )
                        .clickable(role = Role.Tab) { onSelectFilter(filter) }
                        .semantics { selected = isSelected }
                        .testTag("market_pulse_filter_${filter.name.lowercase(Locale.US)}")
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 10.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                        ),
                        color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
    }
}

@Composable
private fun MarketPulseHeaderRow(
    badgeText: String,
    updatedLabel: String,
    isLoading: Boolean,
    showCollapse: Boolean,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    onRefresh: () -> Unit
) {
    val marketColors = LocalMarketColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (showCollapse) {
                    Modifier.clickable(onClick = onToggleExpand)
                } else {
                    Modifier
                }
            )
            .padding(horizontal = 10.dp, vertical = 7.dp)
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
                    text = badgeText,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                )
            }
            if (updatedLabel.isNotBlank()) {
                Text(
                    text = updatedLabel,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                    color = marketColors.subtleText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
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
                    onClick = onRefresh,
                    modifier = Modifier
                        .size(30.dp)
                        .testTag("market_pulse_refresh_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Refresh Market Pulse feed",
                        tint = marketColors.subtleText,
                        modifier = Modifier.size(15.dp)
                    )
                }
            }
            if (showCollapse) {
                IconButton(
                    onClick = onToggleExpand,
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
    }
}

@Composable
private fun MarketPulseEventRow(
    event: StockCorporateEvent,
    marketColors: MarketColors
) {
    val (typeFg, typeBg) = when (event.type) {
        StockEventType.EARNINGS -> marketColors.vwapCyan to marketColors.vwapCyan.copy(alpha = 0.14f)
        StockEventType.DIVIDEND -> marketColors.gain to marketColors.gainContainer
        StockEventType.SPLIT -> marketColors.emaPurple to marketColors.emaPurple.copy(alpha = 0.14f)
        StockEventType.BONUS -> marketColors.signalAmber to marketColors.signalAmberContainer
        StockEventType.BOARD_MEETING -> MaterialTheme.colorScheme.primary to MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
        StockEventType.AGM -> marketColors.subtleText to MaterialTheme.colorScheme.surfaceVariant
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
            .testTag("market_pulse_event_${event.ticker}_${event.type.name.lowercase(Locale.US)}"),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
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
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer
                ) {
                    Text(
                        text = event.ticker,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.5.dp)
                    )
                }
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = typeBg
                ) {
                    Text(
                        text = event.type.label,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                        fontWeight = FontWeight.Bold,
                        color = typeFg,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 5.5.dp, vertical = 1.5.dp)
                    )
                }
                if (event.isUpcoming) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = marketColors.gainContainer.copy(alpha = 0.7f)
                    ) {
                        Text(
                            text = "Upcoming",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp),
                            fontWeight = FontWeight.SemiBold,
                            color = marketColors.gain,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                        )
                    }
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Schedule,
                    contentDescription = "Event date",
                    tint = marketColors.subtleText,
                    modifier = Modifier.size(11.dp)
                )
                Text(
                    text = event.dateLabel,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    fontWeight = if (event.isUpcoming) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (event.isUpcoming) MaterialTheme.colorScheme.onSurface else marketColors.subtleText,
                    maxLines = 1
                )
            }
        }
        Text(
            text = "${event.shortNote} • ${event.source}",
            style = MaterialTheme.typography.bodySmall.copy(
                fontSize = 11.5.sp,
                lineHeight = 15.5.sp
            ),
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.9f),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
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
            .padding(vertical = 6.dp)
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
                fontSize = 12.sp,
                lineHeight = 16.sp
            ),
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}
