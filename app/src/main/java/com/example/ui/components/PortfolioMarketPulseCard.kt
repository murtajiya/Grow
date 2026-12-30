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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Newspaper
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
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
import com.example.data.remote.PulseEventSentiment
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

private sealed class PulseFeedEntry(val key: String, val timestampMillis: Long) {
    data class NewsEntry(val article: PortfolioPulseArticle) :
        PulseFeedEntry("news_${article.id}", article.publishedAtMillis)

    data class EventEntry(val event: StockCorporateEvent) :
        PulseFeedEntry("event_${event.id}", event.eventDateMillis)
}

/**
 * Shared "Market Pulse" news & Regulation 30 corporate announcements feed backed by [NewsHub]
 * and Room (`market_pulse_events`). Strictly sorts items by filing/published timestamp DESC,
 * highlights Penalty / Alert and Order / Positive filings, includes a `Hide Routine` filter chip,
 * and opens a full summary + PDF viewer dialog on tap.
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
    var hideRoutine by rememberSaveable("market_pulse_hide_routine") {
        mutableStateOf(false)
    }
    var selectedEvent by remember { mutableStateOf<StockCorporateEvent?>(null) }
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

    val openSafeUrl: (String?) -> Unit = remember(context) {
        { rawUrl ->
            val safeUrl = rawUrl?.trim().orEmpty()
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

    val articles = remember(newsState.articles) {
        newsState.articles.sortedByDescending { it.publishedAtMillis }
    }
    val allEvents = newsState.events
    val routineCount = remember(allEvents) { allEvents.count { it.isRoutine } }
    val events = remember(allEvents, hideRoutine) {
        val base = if (hideRoutine) allEvents.filterNot { it.isRoutine } else allEvents
        base.sortedByDescending { it.eventDateMillis }
    }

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

    // Strict filingTimestamp DESC across All, News, and Events
    val feedEntries = remember(activeFilter, articles, events) {
        when (activeFilter) {
            MarketPulseFilter.NEWS -> articles.map { PulseFeedEntry.NewsEntry(it) }
            MarketPulseFilter.EVENTS -> events.map { PulseFeedEntry.EventEntry(it) }
            MarketPulseFilter.ALL -> {
                (articles.map { PulseFeedEntry.NewsEntry(it) } +
                    events.map { PulseFeedEntry.EventEntry(it) })
                    .sortedByDescending { it.timestampMillis }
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
        MarketPulseFilter.EVENTS -> when {
            hideRoutine && allEvents.isNotEmpty() ->
                "All recent filings are routine compliance updates. Turn off Hide Routine to view them."
            !newsState.eventsErrorMessage.isNullOrBlank() ->
                "Corporate announcements temporarily unavailable. Tap refresh to retry."
            else ->
                "No recent Regulation 30 announcements or corporate actions found."
        }
        MarketPulseFilter.ALL -> "No recent headlines or corporate announcements found. Tap refresh to retry."
    }

    selectedEvent?.let { event ->
        PulseEventDetailDialog(
            event = event,
            marketColors = marketColors,
            onDismiss = { selectedEvent = null },
            onOpenAttachment = { url -> openSafeUrl(url) }
        )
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
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 10.dp, end = 10.dp, bottom = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        PulseFilterStrip(
                            activeFilter = activeFilter,
                            newsCount = articles.size,
                            eventsCount = events.size,
                            onSelectFilter = { activeFilter = it },
                            modifier = Modifier.weight(1f)
                        )
                        if (activeFilter != MarketPulseFilter.NEWS) {
                            HideRoutineChip(
                                active = hideRoutine,
                                routineCount = routineCount,
                                onToggle = { hideRoutine = !hideRoutine }
                            )
                        }
                    }
                    HorizontalDivider(
                        thickness = 0.75.dp,
                        color = marketColors.cardBorder.copy(alpha = 0.7f)
                    )
                    when {
                        isLoadingAny && feedEntries.isEmpty() -> {
                            Text(
                                text = when (activeFilter) {
                                    MarketPulseFilter.EVENTS -> "Fetching NSE Regulation 30 announcements & corporate actions..."
                                    MarketPulseFilter.NEWS -> "Fetching live headlines for your held stocks..."
                                    MarketPulseFilter.ALL -> "Fetching live news and Regulation 30 announcements..."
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
                                            onClick = { openSafeUrl(entry.article.url) }
                                        )
                                        is PulseFeedEntry.EventEntry -> MarketPulseEventRow(
                                            event = entry.event,
                                            marketColors = marketColors,
                                            onClick = { selectedEvent = entry.event }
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
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        PulseFilterStrip(
                            activeFilter = activeFilter,
                            newsCount = articles.size,
                            eventsCount = events.size,
                            onSelectFilter = { activeFilter = it },
                            modifier = Modifier.weight(1f)
                        )
                        if (activeFilter != MarketPulseFilter.NEWS) {
                            HideRoutineChip(
                                active = hideRoutine,
                                routineCount = routineCount,
                                onToggle = { hideRoutine = !hideRoutine }
                            )
                        }
                    }
                    when {
                        isLoadingAny && feedEntries.isEmpty() -> {
                            Text(
                                text = "Fetching live headlines and announcements...",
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
                                        onClick = { openSafeUrl(entry.article.url) }
                                    )
                                    is PulseFeedEntry.EventEntry -> MarketPulseEventRow(
                                        event = entry.event,
                                        marketColors = marketColors,
                                        onClick = { selectedEvent = entry.event }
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
private fun HideRoutineChip(
    active: Boolean,
    routineCount: Int,
    onToggle: () -> Unit
) {
    val marketColors = LocalMarketColors.current
    val fg = if (active) MaterialTheme.colorScheme.primary else marketColors.subtleText
    val bg = if (active) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
    } else {
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
    }
    val borderColor = if (active) MaterialTheme.colorScheme.primary else marketColors.cardBorder

    Surface(
        shape = RoundedCornerShape(8.dp),
        color = bg,
        border = BorderStroke(0.75.dp, borderColor),
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(8.dp))
            .clickable(role = Role.Checkbox, onClick = onToggle)
            .semantics { selected = active }
            .testTag("market_pulse_hide_routine_chip")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 6.dp)
        ) {
            Icon(
                imageVector = if (active) Icons.Rounded.Check else Icons.Rounded.Tune,
                contentDescription = if (active) "Show routine filings" else "Hide routine filings",
                tint = fg,
                modifier = Modifier.size(13.dp)
            )
            Text(
                text = if (active && routineCount > 0) "Clean (-$routineCount)" else "Hide Routine",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 11.5.sp,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
                ),
                color = fg,
                maxLines = 1,
                softWrap = false
            )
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
        modifier = modifier.testTag("market_pulse_filter_strip")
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
                        .height(32.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(
                            if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent
                        )
                        .clickable(role = Role.Tab) { onSelectFilter(filter) }
                        .semantics { selected = isSelected }
                        .testTag("market_pulse_filter_${filter.name.lowercase(Locale.US)}")
                        .padding(horizontal = 2.dp)
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 11.5.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            letterSpacing = (-0.15).sp
                        ),
                        color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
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
            .padding(horizontal = 10.dp, vertical = 4.dp)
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
                style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp),
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1
            )
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f)
            ) {
                Text(
                    text = badgeText,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                )
            }
            if (updatedLabel.isNotBlank()) {
                Text(
                    text = updatedLabel,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(0.dp)
        ) {
            if (isLoading) {
                CircularProgressIndicator(
                    strokeWidth = 1.8.dp,
                    modifier = Modifier
                        .padding(horizontal = 14.dp)
                        .size(14.dp)
                )
            } else {
                IconButton(
                    onClick = onRefresh,
                    modifier = Modifier.testTag("market_pulse_refresh_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Refresh Market Pulse feed",
                        tint = marketColors.subtleText,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
            if (showCollapse) {
                IconButton(
                    onClick = onToggleExpand,
                    modifier = Modifier.testTag("market_pulse_collapse_button")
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
private fun eventTypeColors(
    event: StockCorporateEvent,
    marketColors: MarketColors
): Pair<Color, Color> = when {
    event.sentiment == PulseEventSentiment.CRITICAL || event.type == StockEventType.PENALTY_ALERT ->
        marketColors.loss to marketColors.lossContainer
    event.type == StockEventType.ORDER_POSITIVE ||
        event.type == StockEventType.DIVIDEND ||
        event.type == StockEventType.BONUS ->
        marketColors.gain to marketColors.gainContainer
    event.type == StockEventType.EARNINGS ->
        marketColors.vwapCyan to marketColors.vwapCyan.copy(alpha = 0.14f)
    event.type == StockEventType.SPLIT ->
        marketColors.emaPurple to marketColors.emaPurple.copy(alpha = 0.14f)
    event.type == StockEventType.BOARD_MEETING ->
        MaterialTheme.colorScheme.primary to MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
    else ->
        marketColors.subtleText to MaterialTheme.colorScheme.surfaceVariant
}

@Composable
private fun MarketPulseEventRow(
    event: StockCorporateEvent,
    marketColors: MarketColors,
    onClick: () -> Unit
) {
    val (typeFg, typeBg) = eventTypeColors(event, marketColors)
    val isCritical = event.sentiment == PulseEventSentiment.CRITICAL ||
        event.type == StockEventType.PENALTY_ALERT
    val showSummary = event.summary.isNotBlank() &&
        !event.summary.equals(event.shortNote, ignoreCase = true)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(onClick = onClick)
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
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 6.5.dp, vertical = 2.5.dp)
                    )
                }
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = typeBg
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                        modifier = Modifier.padding(horizontal = 6.5.dp, vertical = 2.5.dp)
                    ) {
                        if (isCritical) {
                            Icon(
                                imageVector = Icons.Rounded.Warning,
                                contentDescription = "Critical filing",
                                tint = typeFg,
                                modifier = Modifier.size(11.5.dp)
                            )
                        }
                        Text(
                            text = event.type.label,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                            fontWeight = FontWeight.Bold,
                            color = typeFg,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (event.isUpcoming) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = marketColors.gainContainer.copy(alpha = 0.78f)
                    ) {
                        Text(
                            text = "Upcoming",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                            fontWeight = FontWeight.SemiBold,
                            color = marketColors.gain,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.5.dp)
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
                    contentDescription = "Filing date",
                    tint = if (isCritical) typeFg else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(12.dp)
                )
                Text(
                    text = event.dateLabel,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                    fontWeight = if (event.isUpcoming || isCritical) FontWeight.SemiBold else FontWeight.Medium,
                    color = when {
                        isCritical -> typeFg
                        event.isUpcoming -> MaterialTheme.colorScheme.onSurface
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1
                )
                if (!event.attachmentUrl.isNullOrBlank()) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                        contentDescription = "Has filing PDF",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(12.dp)
                    )
                }
            }
        }
        Text(
            text = "${event.shortNote} • ${event.source}",
            style = MaterialTheme.typography.bodySmall.copy(
                fontSize = 14.sp,
                lineHeight = 19.sp
            ),
            fontWeight = if (isCritical) FontWeight.SemiBold else FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        if (showSummary) {
            Text(
                text = event.summary,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontSize = 12.5.sp,
                    lineHeight = 17.sp
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.88f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun PulseEventDetailDialog(
    event: StockCorporateEvent,
    marketColors: MarketColors,
    onDismiss: () -> Unit,
    onOpenAttachment: (String) -> Unit
) {
    val (typeFg, typeBg) = eventTypeColors(event, marketColors)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer
                    ) {
                        Text(
                            text = event.ticker,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = typeBg
                    ) {
                        Text(
                            text = event.type.label,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = typeFg,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
                Text(
                    text = event.shortNote,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "${event.dateLabel} • Source: ${event.source}",
                    style = MaterialTheme.typography.labelSmall,
                    color = marketColors.subtleText
                )
                HorizontalDivider(color = marketColors.cardBorder.copy(alpha = 0.7f))
                Text(
                    text = event.summary.ifBlank { event.shortNote },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        },
        confirmButton = {
            val attachment = event.attachmentUrl?.takeIf { it.startsWith("https://", ignoreCase = true) }
            if (attachment != null) {
                Button(
                    onClick = { onOpenAttachment(attachment) },
                    modifier = Modifier.testTag("market_pulse_open_pdf_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.size(6.dp))
                    Text("Open PDF / Source")
                }
            } else {
                TextButton(onClick = onDismiss) {
                    Text("Close")
                }
            }
        },
        dismissButton = {
            if (!event.attachmentUrl.isNullOrBlank()) {
                TextButton(onClick = onDismiss) {
                    Text("Close")
                }
            }
        }
    )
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
            .heightIn(min = 48.dp)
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
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 6.5.dp, vertical = 2.5.dp)
                    )
                }
                Text(
                    text = article.publisher,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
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
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                    contentDescription = "Open article",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(12.dp)
                )
            }
        }
        Spacer(modifier = Modifier.height(0.dp))
        Text(
            text = article.title,
            style = MaterialTheme.typography.bodySmall.copy(
                fontSize = 14.sp,
                lineHeight = 19.sp
            ),
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}
