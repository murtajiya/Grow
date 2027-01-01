package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.repository.AnalystRatingHub
import com.example.data.repository.AtomicMarketSnapshotHub
import com.example.data.repository.QuoteHub
import com.example.data.repository.TechnicalScoreHub
import com.example.data.repository.UnifiedVolumeGainerEngine
import com.example.data.repository.VgTimeframe
import com.example.data.repository.VolumeGainerEngine
import com.example.domain.indicator.AttributeInput
import com.example.domain.indicator.ScreenerAttributeFilter
import com.example.domain.indicator.StockAttributeEngine
import com.example.domain.indicator.TechnicalIndicators
import com.example.domain.indicator.UnifiedScoreEngine
import com.example.domain.model.ChartTimeframe
import com.example.notifications.ScreenerNewStockAlertTracker
import com.example.ui.theme.LocalMarketColors
import com.example.ui.theme.TabularPriceStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * Unified Card View shared across Screener, Portfolio, Watchlist, and New Stocks Watchlist.
 * Reads strictly from the single cached [AtomicMarketSnapshotHub] StateFlow pipeline
 * (zero duplicate calculations, zero extra network calls) and exposes every metric & sort
 * column available in [TradingViewCompactTable].
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TradingViewUnifiedCardsList(
    items: List<MultiModeStockItem>,
    isPortfolio: Boolean,
    onStockClick: (String) -> Unit,
    modifier: Modifier = Modifier,
    tabKey: String = if (isPortfolio) "portfolio" else "screener",
    syncedTsTimeframe: ChartTimeframe? = null,
    onTsTimeframeChanged: ((ChartTimeframe) -> Unit)? = null,
    showNewStocksColumns: Boolean = false,
    watchlistSymbols: Set<String> = emptySet(),
    onToggleWatchlist: ((String) -> Unit)? = null,
    onDeleteStock: ((String) -> Unit)? = null,
    onAnalyzeClick: ((String) -> Unit)? = null,
    headerContent: (LazyListScope.() -> Unit)? = null,
    cardFooter: (@Composable (MultiModeStockItem) -> Unit)? = null
) {
    val marketColors = LocalMarketColors.current
    val listState = rememberLazyListState()

    val atomicSnapshot by AtomicMarketSnapshotHub.snapshot.collectAsStateWithLifecycle()
    val hubScores = atomicSnapshot.hubScores
    val vgMap = atomicSnapshot.vgResults
    val uvgMap = atomicSnapshot.unifiedVgResults
    val mvgMap = atomicSnapshot.mvgResults
    val unifiedMap = atomicSnapshot.unifiedScores
    val liveQuotes = atomicSnapshot.liveQuotes
    val ranges52W = atomicSnapshot.ranges52W
    val analystRatings by AnalystRatingHub.ratings.collectAsStateWithLifecycle()

    val showAttributeControls = !isPortfolio && !showNewStocksColumns &&
        (tabKey.startsWith("screener") || tabKey == "master_quality" || tabKey == "dynamic_setups")

    var sortCol by rememberSaveable("tv_table_sort_col_$tabKey") {
        mutableStateOf(if (showNewStocksColumns) CompactTableSortCol.DETECTED_AT else CompactTableSortCol.CHG)
    }
    var sortAsc by rememberSaveable("tv_table_sort_asc_$tabKey") { mutableStateOf(false) }
    var showSortMenu by remember { mutableStateOf(false) }

    val (selectedTsTimeframe, onSelectTsTimeframe) = rememberPersistedTableTsTimeframe(
        tabKey = tabKey,
        defaultTimeframe = ChartTimeframe.M15,
        syncedTsTimeframe = syncedTsTimeframe,
        onTsTimeframeChanged = onTsTimeframeChanged
    )
    val (selectedVgTimeframe, onSelectVgTimeframe) = rememberPersistedTableVgTimeframe(
        tabKey = tabKey,
        defaultTimeframe = VgTimeframe.M15
    )
    val (selectedVgMetric, _) = rememberPersistedTableVgMetric(tabKey = tabKey)

    val (selectedReturnPeriod, _) = rememberPersistedTableReturnPeriod(tabKey, defaultPeriod = TableReturnPeriod.Y3)
    val (selectedFsMetric, _) = rememberPersistedFsSubMetric(tabKey)
    val (selectedMsMetric, _) = rememberPersistedMsSubMetric(tabKey)
    val (selectedRsMetric, _) = rememberPersistedRsSubMetric(tabKey)
    val (selectedSsMetric, _) = rememberPersistedSsSubMetric(tabKey)

    val applicableSortCols = remember(isPortfolio, showNewStocksColumns) {
        buildList {
            add(CompactTableSortCol.SYMBOL)
            add(CompactTableSortCol.CHG)
            add(CompactTableSortCol.TS)
            add(CompactTableSortCol.VG)
            add(CompactTableSortCol.VOL_PCT)
            add(CompactTableSortCol.HIGH_52W_DOWN)
            add(CompactTableSortCol.LOW_52W_UP)
            add(CompactTableSortCol.TOTAL)
            add(CompactTableSortCol.FS)
            add(CompactTableSortCol.MS)
            add(CompactTableSortCol.RS)
            add(CompactTableSortCol.SS)
            if (isPortfolio) add(CompactTableSortCol.PNL)
            if (showNewStocksColumns) {
                add(CompactTableSortCol.SOURCE)
                add(CompactTableSortCol.DETECTED_AT)
            }
        }
    }

    val effectiveSortCol = when {
        sortCol !in applicableSortCols -> if (showNewStocksColumns) CompactTableSortCol.DETECTED_AT else CompactTableSortCol.CHG
        else -> sortCol
    }

    val liveItems = remember(items, liveQuotes, ranges52W) {
        val deduped = items.distinctBy { it.symbol.trim().uppercase(Locale.US) }
        deduped.map { item ->
            val withLive = if (liveQuotes.isEmpty()) item
            else item.applyLiveQuoteSnapshot(QuoteHub.resolveLiveSnapshot(liveQuotes, item.symbol))
            withLive.applyCached52WeekRange(
                AtomicMarketSnapshotHub.resolve52WeekRange(ranges52W, item.symbol)
            )
        }
    }

    val normalizedWatchlist = remember(watchlistSymbols) {
        watchlistSymbols.mapTo(HashSet(watchlistSymbols.size * 2)) {
            it.trim().uppercase(Locale.US)
        }
    }

    var attributeTagsBySymbol by remember { mutableStateOf<Map<String, List<String>>>(emptyMap()) }
    LaunchedEffect(liveItems, unifiedMap) {
        attributeTagsBySymbol = withContext(Dispatchers.Default) {
            val inputs = liveItems.map { item ->
                val u = UnifiedScoreEngine.resolve(unifiedMap, item.symbol)
                AttributeInput(
                    symbol = item.symbol,
                    sector = item.sector,
                    tot = u?.ossScore ?: u?.totalScore ?: item.total,
                    fs = u?.fsScore ?: item.fs,
                    ts = u?.tsScore ?: item.ts,
                    rs = u?.rsScore ?: item.rs,
                    ss = u?.ssScore ?: item.ss,
                    fPct = u?.ssSummary?.pdfQoqPct?.takeIf { it.isFinite() } ?: item.fPct,
                    yoyGrowthPct = item.growthPct,
                    peRatio = item.peRatio,
                    pbRatio = item.pbRatio,
                    roePct = item.roePct,
                    rocePct = item.rocePct,
                    marginDeltaPct = item.marginDeltaPct,
                    mas = u?.masScore ?: item.mas,
                    coveragePct = u?.coveragePct ?: 100,
                    isLimitedHistory = u?.isLimitedHistory ?: false
                )
            }
            val computed = StockAttributeEngine.computeTagsBySymbol(inputs)
            if (inputs.size >= 40) {
                StockAttributeEngine.publishCachedTags(computed)
                computed
            } else {
                computed.mapValues { (sym, localTags) ->
                    val cached = StockAttributeEngine.resolveCachedTags(sym).orEmpty()
                    if (cached.isEmpty()) localTags else (cached + localTags).distinct()
                }
            }
        }
    }

    var sortedItems by remember { mutableStateOf(liveItems) }
    LaunchedEffect(
        liveItems,
        effectiveSortCol,
        sortAsc,
        selectedTsTimeframe,
        selectedVgTimeframe,
        selectedReturnPeriod,
        selectedFsMetric,
        selectedMsMetric,
        selectedRsMetric,
        selectedSsMetric,
        hubScores,
        selectedVgMetric,
        vgMap,
        uvgMap,
        mvgMap,
        unifiedMap,
        attributeTagsBySymbol
    ) {
        sortedItems = withContext(Dispatchers.Default) {
            val deduped = liveItems.distinctBy { it.symbol.trim().uppercase(Locale.US) }
            sortCompactTableItems(
                items = deduped,
                sortCol = effectiveSortCol,
                sortAsc = sortAsc,
                tsTimeframe = selectedTsTimeframe,
                hubScores = hubScores,
                vgMetric = selectedVgMetric,
                vgMap = vgMap,
                unifiedMap = unifiedMap,
                uvgMap = uvgMap,
                mvgMap = mvgMap,
                vgTimeframe = selectedVgTimeframe,
                returnPeriod = selectedReturnPeriod,
                fsMetric = selectedFsMetric,
                msMetric = selectedMsMetric,
                rsMetric = selectedRsMetric,
                ssMetric = selectedSsMetric
            )
        }
    }

    var tsMenuSymbol by remember { mutableStateOf<String?>(null) }
    var vgMenuSymbol by remember { mutableStateOf<String?>(null) }
    var actionMenuSymbol by remember { mutableStateOf<String?>(null) }
    var portfolioAlertTarget by remember { mutableStateOf<Triple<String, String, String>?>(null) }
    val pfAlertRules by com.example.notifications.PortfolioAlertEngine.rulesBySymbol.collectAsStateWithLifecycle()

    portfolioAlertTarget?.let { (sym, tkr, cname) ->
        PortfolioAlertConfigSheet(
            symbol = sym,
            ticker = tkr,
            companyName = cname,
            onDismiss = { portfolioAlertTarget = null }
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag("tv_unified_cards_view_$tabKey")
    ) {
        // Unified sort & MTF timeframe strip matching Table View columns
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface)
                .padding(horizontal = 8.dp, vertical = 3.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                    border = BorderStroke(0.75.dp, marketColors.cardBorder),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { showSortMenu = true }
                        .testTag("tv_cards_sort_dropdown_$tabKey")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                    ) {
                        val sortText = when (effectiveSortCol) {
                            CompactTableSortCol.TS -> "Sort: TS (${selectedTsTimeframe.compactTableLabel()})"
                            CompactTableSortCol.VG -> "Sort: VG (${selectedVgTimeframe.dropdownLabel})"
                            CompactTableSortCol.TOTAL -> "Sort: OSS/TOT"
                            else -> "Sort: ${effectiveSortCol.label}"
                        }
                        Text(
                            text = sortText,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            softWrap = false
                        )
                        Icon(
                            imageVector = Icons.Rounded.ArrowDropDown,
                            contentDescription = "Choose sort column",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
                DropdownMenu(
                    expanded = showSortMenu,
                    onDismissRequest = { showSortMenu = false },
                    modifier = Modifier.testTag("tv_cards_sort_menu_$tabKey")
                ) {
                    applicableSortCols.forEach { col ->
                        val isActive = col == effectiveSortCol
                        val label = when (col) {
                            CompactTableSortCol.TS -> "TS (${selectedTsTimeframe.compactTableLabel()})"
                            CompactTableSortCol.VG -> "VG (${selectedVgTimeframe.dropdownLabel})"
                            CompactTableSortCol.TOTAL -> "OSS / TOT"
                            else -> col.label
                        }
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        fontWeight = if (isActive) FontWeight.Bold else FontWeight.Normal
                                    ),
                                    color = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                )
                            },
                            trailingIcon = if (isActive) {
                                {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = "Active sort",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(15.dp)
                                    )
                                }
                            } else null,
                            onClick = {
                                if (sortCol == col) {
                                    sortAsc = !sortAsc
                                } else {
                                    sortCol = col
                                    sortAsc = col == CompactTableSortCol.SYMBOL
                                }
                                showSortMenu = false
                            }
                        )
                    }
                }
            }

            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f),
                border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { sortAsc = !sortAsc }
                    .testTag("tv_cards_sort_dir_$tabKey")
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 5.dp)
                ) {
                    Icon(
                        imageVector = if (sortAsc) Icons.Rounded.ArrowUpward else Icons.Rounded.ArrowDownward,
                        contentDescription = if (sortAsc) "Ascending" else "Descending",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(13.dp)
                    )
                    Text(
                        text = if (sortAsc) "Asc" else "Desc",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }

            Spacer(modifier = Modifier.weight(1f))

            Text(
                text = "${sortedItems.size} stocks",
                style = TabularPriceStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
                color = marketColors.subtleText,
                maxLines = 1,
                softWrap = false
            )
        }

        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 4.dp, bottom = 14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .testTag("tv_unified_cards_list_$tabKey")
        ) {
            if (headerContent != null) {
                headerContent()
            }
            items(
                items = sortedItems,
                key = { it.symbol },
                contentType = { "tv_unified_stock_card" }
            ) { item ->
                val normSym = item.symbol.trim().uppercase(Locale.US)
                val unified = UnifiedScoreEngine.resolve(unifiedMap, item.symbol)
                val tsScore = item.tsScoreFor(selectedTsTimeframe, hubScores)
                val tsRating = item.tsRatingFor(selectedTsTimeframe, hubScores)
                val ossScore = unified?.ossScore ?: unified?.totalScore ?: item.total
                val fsScore = unified?.fsScore ?: item.fs
                val msScore = unified?.msScore ?: item.ms
                val rsScore = unified?.rsScore ?: item.rs
                val ssScore = unified?.ssScore ?: item.ss
                val masScore = unified?.masScore ?: item.mas
                val fPct = unified?.ssSummary?.pdfQoqPct?.takeIf { it.isFinite() } ?: item.fPct
                val retYtd = item.returnPctFor(TableReturnPeriod.YTD, unified)
                val ret3Y = unified?.rsSummary?.return3Y?.takeIf { it.isFinite() } ?: item.return3Y
                val ret5Y = unified?.rsSummary?.return5Y?.takeIf { it.isFinite() } ?: item.return5Y
                val mvgTf = com.example.domain.indicator.MvgTimeframe.fromLabel(selectedVgTimeframe.key)
                    ?: com.example.domain.indicator.MvgTimeframe.M15
                val mvgSnap = com.example.data.repository.MasterVolumeGainerHub.resolve(mvgMap, item.symbol)
                val mvgRes = mvgSnap?.forTimeframe(mvgTf)
                val vgScore = mvgRes?.score
                val volPct = item.vgChangePctFor(selectedVgMetric, vgMap) ?: item.volumeChangePct
                val isWatchlisted = normSym in normalizedWatchlist
                val isPositive = item.changePct >= 0.0
                val changeColor = if (isPositive) marketColors.gain else marketColors.loss
                val isDarkRow = MaterialTheme.colorScheme.background.luminance() < 0.5f

                val resolvedTags = (
                    StockAttributeEngine.resolveCachedTags(normSym).orEmpty() +
                        attributeTagsBySymbol[normSym].orEmpty() +
                        item.attributes
                    ).distinct()
                val leadLabel = StockAttributeEngine.resolveLeadershipLabel(item.symbol, item.sector)
                val displayBadges = buildList {
                    if (leadLabel != "N/A") add(leadLabel)
                    resolvedTags.forEach { tag ->
                        if (size < 5 && tag !in this) add(tag)
                    }
                }

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(0.8.dp, marketColors.cardBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onStockClick(item.symbol) }
                        .testTag("tv_unified_card_${item.ticker}")
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                    ) {
                        // Compact 2-line Card Header:
                        // Row 1: Full SYMBOL + NSE/BSE badge | Live LTP + horizontal P&L pill + single ⋮ Master Action icon
                        // Row 2: Company name (muted, single line ellipsis)
                        val exchangeBadge = item.exchange.trim().uppercase(Locale.US).ifBlank { "NSE" }
                        val pfRuleEnabled = if (isPortfolio) {
                            pfAlertRules[
                                com.example.notifications.PortfolioAlertEngine.normalizeSymbol(item.symbol)
                            ]?.isEnabled != false
                        } else {
                            false
                        }
                        val hasCardActions = onToggleWatchlist != null || isPortfolio || onAnalyzeClick != null || onDeleteStock != null
                        val isMenuOpen = actionMenuSymbol == item.symbol

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            // Left: Full SYMBOL + subtle exchange badge
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = item.ticker,
                                    style = MaterialTheme.typography.titleSmall.copy(
                                        fontSize = 13.5.sp,
                                        lineHeight = 16.sp,
                                        fontWeight = FontWeight.ExtraBold
                                    ),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                Surface(
                                    shape = RoundedCornerShape(3.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
                                ) {
                                    Text(
                                        text = exchangeBadge,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = 7.5.sp,
                                            lineHeight = 9.sp,
                                            fontWeight = FontWeight.SemiBold
                                        ),
                                        color = marketColors.subtleText,
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = Modifier.padding(horizontal = 3.5.dp, vertical = 1.dp)
                                    )
                                }
                            }

                            // Center-Right: Live traded volume in compact Indian short format (e.g., 12.4L, 2.3Cr)
                            val volShort = formatIndianShortVolume(item.currentVolume)
                            if (volShort.isNotEmpty()) {
                                Text(
                                    text = volShort,
                                    style = TabularPriceStyle.copy(
                                        fontSize = 9.5.sp,
                                        lineHeight = 11.sp,
                                        fontWeight = FontWeight.Medium
                                    ),
                                    color = marketColors.subtleText,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier
                                        .padding(end = 6.dp)
                                        .testTag("tv_card_vol_${item.ticker}")
                                )
                            }

                            // Right: Live LTP + horizontal P&L pill (Portfolio) + single ⋮ Master Action icon
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = if (item.ltp > 0.0) "₹${Formatters.formatNumber(item.ltp)}" else "—",
                                    style = TabularPriceStyle.copy(
                                        fontSize = 12.5.sp,
                                        lineHeight = 15.sp,
                                        fontWeight = FontWeight.Bold
                                    ),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    softWrap = false
                                )
                                if (isPortfolio && item.pnlPct != null && item.pnlPct.isFinite()) {
                                    val pnlFg = if (item.pnlPct >= 0.0) marketColors.gain else marketColors.loss
                                    Surface(
                                        shape = RoundedCornerShape(4.dp),
                                        color = pnlFg.copy(alpha = 0.14f),
                                        border = BorderStroke(0.5.dp, pnlFg.copy(alpha = 0.35f))
                                    ) {
                                        Text(
                                            text = "P&L ${Formatters.formatSignedPercent(item.pnlPct)}",
                                            style = TabularPriceStyle.copy(
                                                fontSize = 8.5.sp,
                                                lineHeight = 10.sp,
                                                fontWeight = FontWeight.Bold
                                            ),
                                            color = pnlFg,
                                            maxLines = 1,
                                            softWrap = false,
                                            modifier = Modifier.padding(horizontal = 4.5.dp, vertical = 1.5.dp)
                                        )
                                    }
                                }
                                if (hasCardActions) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Box(
                                            contentAlignment = Alignment.Center,
                                            modifier = Modifier
                                                .size(26.dp)
                                                .clip(RoundedCornerShape(6.dp))
                                                .clickable { actionMenuSymbol = item.symbol }
                                                .testTag("tv_card_more_${item.ticker}")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.MoreVert,
                                                contentDescription = "Actions for ${item.ticker}",
                                                tint = if (isMenuOpen) {
                                                    MaterialTheme.colorScheme.primary
                                                } else {
                                                    marketColors.subtleText
                                                },
                                                modifier = Modifier.size(17.dp)
                                            )
                                        }
                                        DropdownMenu(
                                            expanded = isMenuOpen,
                                            onDismissRequest = { actionMenuSymbol = null },
                                            containerColor = MaterialTheme.colorScheme.surface,
                                            shape = RoundedCornerShape(10.dp),
                                            shadowElevation = 6.dp,
                                            border = BorderStroke(0.75.dp, marketColors.cardBorder)
                                        ) {
                                            if (onToggleWatchlist != null) {
                                                DropdownMenuItem(
                                                    text = {
                                                        Text(
                                                            text = if (isWatchlisted) "Remove from Watchlist" else "Add to Watchlist",
                                                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                                            color = MaterialTheme.colorScheme.onSurface
                                                        )
                                                    },
                                                    leadingIcon = {
                                                        Icon(
                                                            imageVector = if (isWatchlisted) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                                                            contentDescription = null,
                                                            tint = if (isWatchlisted) MaterialTheme.colorScheme.primary else marketColors.subtleText,
                                                            modifier = Modifier.size(16.dp)
                                                        )
                                                    },
                                                    onClick = {
                                                        actionMenuSymbol = null
                                                        onToggleWatchlist(item.symbol)
                                                    },
                                                    modifier = Modifier.testTag("tv_card_bookmark_${item.ticker}")
                                                )
                                            }
                                            if (isPortfolio) {
                                                DropdownMenuItem(
                                                    text = {
                                                        Text(
                                                            text = "Set Alert",
                                                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                                            color = MaterialTheme.colorScheme.onSurface
                                                        )
                                                    },
                                                    leadingIcon = {
                                                        Icon(
                                                            imageVector = if (pfRuleEnabled) {
                                                                Icons.Rounded.NotificationsActive
                                                            } else {
                                                                Icons.Rounded.NotificationsNone
                                                            },
                                                            contentDescription = null,
                                                            tint = if (pfRuleEnabled) MaterialTheme.colorScheme.primary else marketColors.subtleText,
                                                            modifier = Modifier.size(16.dp)
                                                        )
                                                    },
                                                    onClick = {
                                                        actionMenuSymbol = null
                                                        portfolioAlertTarget = Triple(item.symbol, item.ticker, item.companyName)
                                                    },
                                                    modifier = Modifier.testTag("tv_card_pf_alert_${item.ticker}")
                                                )
                                            }
                                            if (onAnalyzeClick != null) {
                                                DropdownMenuItem(
                                                    text = {
                                                        Text(
                                                            text = "AI Analysis",
                                                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                                            color = MaterialTheme.colorScheme.onSurface
                                                        )
                                                    },
                                                    leadingIcon = {
                                                        Icon(
                                                            imageVector = Icons.Rounded.AutoAwesome,
                                                            contentDescription = null,
                                                            tint = MaterialTheme.colorScheme.primary,
                                                            modifier = Modifier.size(16.dp)
                                                        )
                                                    },
                                                    onClick = {
                                                        actionMenuSymbol = null
                                                        onAnalyzeClick(item.symbol)
                                                    },
                                                    modifier = Modifier.testTag("tv_card_analyze_${item.ticker}")
                                                )
                                            }
                                            if (onDeleteStock != null) {
                                                if (onToggleWatchlist != null || isPortfolio || onAnalyzeClick != null) {
                                                    HorizontalDivider(
                                                        thickness = 0.5.dp,
                                                        color = marketColors.cardBorder.copy(alpha = 0.6f)
                                                    )
                                                }
                                                DropdownMenuItem(
                                                    text = {
                                                        Text(
                                                            text = "Delete / Remove",
                                                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                                                            color = MaterialTheme.colorScheme.error
                                                        )
                                                    },
                                                    leadingIcon = {
                                                        Icon(
                                                            imageVector = Icons.Rounded.DeleteOutline,
                                                            contentDescription = null,
                                                            tint = MaterialTheme.colorScheme.error,
                                                            modifier = Modifier.size(16.dp)
                                                        )
                                                    },
                                                    onClick = {
                                                        actionMenuSymbol = null
                                                        onDeleteStock(item.symbol)
                                                    },
                                                    modifier = Modifier.testTag("tv_card_delete_${item.ticker}")
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(2.dp))

                        // Row 2: Company name (+ optional sector) muted single line
                        Text(
                            text = buildString {
                                append(item.companyName.ifBlank { item.ticker })
                                if (item.sector.isNotBlank()) {
                                    append(" • ")
                                    append(item.sector)
                                }
                            },
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 9.5.sp,
                                lineHeight = 12.sp
                            ),
                            color = marketColors.subtleText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.fillMaxWidth()
                        )

                        Spacer(modifier = Modifier.height(6.dp))

                        // Optional Source / Detection / Matched Groups strip
                        if (showNewStocksColumns || item.matchedGroups.isNotEmpty()) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                if (!item.sourceScreenerName.isNullOrBlank()) {
                                    TinyCardPill(
                                        label = item.sourceScreenerName,
                                        fg = MaterialTheme.colorScheme.primary,
                                        bg = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                                    )
                                }
                                if (showNewStocksColumns && (item.detectedAtMillis ?: 0L) > 0L) {
                                    TinyCardPill(
                                        label = ScreenerNewStockAlertTracker.formatDetectionDateTimeIst(item.detectedAtMillis ?: 0L),
                                        fg = marketColors.subtleText,
                                        bg = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                                    )
                                }
                                item.matchedGroups.take(3).forEach { groupName ->
                                    TinyCardPill(
                                        label = groupName,
                                        fg = MaterialTheme.colorScheme.tertiary,
                                        bg = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f)
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                        }

                        // Canonical Sequential Color-Coded Metric Pills:
                        // D% | TS (MTF) | VG (MTF) | VG% | H% | L% | OSS | FS | MS | RS | SS | AR | SSA
                        val cardFsVal = resolveFsSubMetricValue(
                            metric = selectedFsMetric,
                            scores = unified,
                            fallbackFs = fsScore,
                            fallbackRoe = item.roePct,
                            fallbackRoce = item.rocePct,
                            fallbackPe = item.peRatio,
                            fallbackPb = item.pbRatio,
                            fallbackDebtEq = item.debtToEquity,
                            fallbackSalesGrowth = item.salesGrowthPct,
                            fallbackProfitGrowth = item.profitGrowthPct ?: item.growthPct,
                            fallbackMarketCapCr = item.marketCapCr
                        )
                        val cardMsVal = resolveMsSubMetricValue(
                            metric = selectedMsMetric,
                            scores = unified,
                            fallbackMs = msScore,
                            fallbackOpm = item.opmPct,
                            fallbackNpm = item.npmPct,
                            fallbackEbitda = item.ebitdaMarginPct,
                            fallbackMarginDelta = item.marginDeltaPct,
                            fallbackOpmVsSector = item.opmVsSectorPct
                        )
                        val cardRsVal = resolveRsSubMetricValue(
                            metric = selectedRsMetric,
                            scores = unified,
                            fallbackRs = rsScore,
                            fallbackYtd = retYtd,
                            fallback3Y = ret3Y,
                            fallback5Y = ret5Y
                        )
                        val cardSsVal = resolveSsSubMetricValue(
                            metric = selectedSsMetric,
                            scores = unified,
                            fallbackSs = ssScore,
                            fallbackFPct = fPct
                        )
                        val volPctColor = when {
                            volPct == null || !volPct.isFinite() -> marketColors.subtleText
                            volPct > 0.0 -> marketColors.gain
                            volPct < -20.0 -> marketColors.loss
                            else -> marketColors.signalAmber
                        }
                        val h52Color = when {
                            item.downFrom52WHighPct == null || !item.downFrom52WHighPct.isFinite() -> marketColors.subtleText
                            item.downFrom52WHighPct <= 5.0 -> marketColors.gain
                            item.downFrom52WHighPct <= 20.0 -> marketColors.signalAmber
                            else -> marketColors.loss
                        }
                        val l52Color = when {
                            item.upFrom52WLowPct == null || !item.upFrom52WLowPct.isFinite() -> marketColors.subtleText
                            item.upFrom52WLowPct >= 20.0 -> marketColors.gain
                            item.upFrom52WLowPct >= 5.0 -> marketColors.signalAmber
                            else -> marketColors.loss
                        }
                        val (vgColor, _) = mvgPressureColors(
                            status = mvgRes?.pressureStatus,
                            marketColors = marketColors,
                            isDark = isDarkRow
                        )
                        val ossColor = when {
                            ossScore == null -> marketColors.subtleText
                            ossScore >= 65 -> marketColors.gain
                            ossScore >= 45 -> marketColors.signalAmber
                            else -> marketColors.loss
                        }
                        val (tsFg, _) = scoreColors(tsRating, marketColors)
                        val tsPillColor = when {
                            tsScore >= 60 -> marketColors.gain
                            tsScore >= 40 -> marketColors.signalAmber
                            else -> tsFg
                        }

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            // 1. D%
                            SequentialCardMetricPill(
                                label = "D%",
                                value = Formatters.formatSignedPercent(item.changePct),
                                fg = if (item.changePct > 0.0) marketColors.gain else if (item.changePct < 0.0) marketColors.loss else marketColors.signalAmber
                            )
                            // 2. TS (MTF) tappable
                            Box {
                                SequentialCardMetricPill(
                                    label = "TS ${selectedTsTimeframe.compactTableLabel()}▾",
                                    value = tsScore.toString(),
                                    fg = tsPillColor,
                                    onClick = { tsMenuSymbol = item.symbol }
                                )
                                DropdownMenu(
                                    expanded = tsMenuSymbol == item.symbol,
                                    onDismissRequest = { tsMenuSymbol = null }
                                ) {
                                    ChartTimeframe.entries.forEach { tf ->
                                        val tfScore = item.tsScoreFor(tf, hubScores)
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = "${tf.compactTableLabel()}  •  TS $tfScore",
                                                    style = TabularPriceStyle.copy(
                                                        fontSize = 11.sp,
                                                        fontWeight = if (tf == selectedTsTimeframe) FontWeight.Bold else FontWeight.Normal
                                                    )
                                                )
                                            },
                                            onClick = {
                                                onSelectTsTimeframe(tf)
                                                tsMenuSymbol = null
                                            }
                                        )
                                    }
                                }
                            }
                            // 3. MVG (MTF) tappable — color strictly follows Pressure Status
                            Box {
                                SequentialCardMetricPill(
                                    label = "MVG ${selectedVgTimeframe.dropdownLabel}▾",
                                    value = com.example.data.repository.MasterVolumeGainerHub.formatScore(vgScore),
                                    fg = vgColor,
                                    onClick = { vgMenuSymbol = item.symbol }
                                )
                                DropdownMenu(
                                    expanded = vgMenuSymbol == item.symbol,
                                    onDismissRequest = { vgMenuSymbol = null }
                                ) {
                                    VgTimeframe.entries.forEach { tf ->
                                        val rowMvgTf = com.example.domain.indicator.MvgTimeframe.fromLabel(tf.key)
                                            ?: com.example.domain.indicator.MvgTimeframe.M15
                                        val tfRes = mvgSnap?.forTimeframe(rowMvgTf)
                                        val (tfColor, _) = mvgPressureColors(tfRes?.pressureStatus, marketColors, isDarkRow)
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = "${tf.dropdownLabel}  •  MVG ${com.example.data.repository.MasterVolumeGainerHub.formatScore(tfRes?.score)}",
                                                    color = tfColor,
                                                    style = TabularPriceStyle.copy(
                                                        fontSize = 11.sp,
                                                        fontWeight = if (tf == selectedVgTimeframe) FontWeight.Bold else FontWeight.Normal
                                                    )
                                                )
                                            },
                                            onClick = {
                                                onSelectVgTimeframe(tf)
                                                vgMenuSymbol = null
                                            }
                                        )
                                    }
                                }
                            }
                            // 4. VG%
                            SequentialCardMetricPill(
                                label = "VG%",
                                value = formatCompactVolPercent(volPct),
                                fg = volPctColor
                            )
                            // 5. H%
                            SequentialCardMetricPill(
                                label = "H%",
                                value = formatCompact52WDownPercent(item.downFrom52WHighPct),
                                fg = h52Color
                            )
                            // 6. L%
                            SequentialCardMetricPill(
                                label = "L%",
                                value = formatCompact52WUpPercent(item.upFrom52WLowPct),
                                fg = l52Color
                            )
                            // 7. OSS
                            SequentialCardMetricPill(
                                label = "OSS",
                                value = ossScore?.toString() ?: "—",
                                fg = ossColor
                            )
                            // 8. FS
                            SequentialCardMetricPill(
                                label = selectedFsMetric.shortLabel,
                                value = formatFsSubMetric(selectedFsMetric, cardFsVal),
                                fg = colorForSubMetric(
                                    cardFsVal,
                                    selectedFsMetric == FsSubMetric.SCORE || selectedFsMetric == FsSubMetric.VAL,
                                    selectedFsMetric == FsSubMetric.SALES_GROWTH || selectedFsMetric == FsSubMetric.PROFIT_GROWTH,
                                    marketColors
                                )
                            )
                            // 9. MS
                            SequentialCardMetricPill(
                                label = selectedMsMetric.shortLabel,
                                value = formatMsSubMetric(selectedMsMetric, cardMsVal),
                                fg = colorForSubMetric(
                                    cardMsVal,
                                    selectedMsMetric == MsSubMetric.SCORE,
                                    selectedMsMetric == MsSubMetric.MARGIN_DELTA || selectedMsMetric == MsSubMetric.OPM_VS_SECTOR,
                                    marketColors
                                )
                            )
                            // 10. RS
                            SequentialCardMetricPill(
                                label = selectedRsMetric.shortLabel,
                                value = formatRsSubMetric(selectedRsMetric, cardRsVal),
                                fg = colorForSubMetric(
                                    cardRsVal,
                                    selectedRsMetric == RsSubMetric.SCORE,
                                    selectedRsMetric != RsSubMetric.SCORE,
                                    marketColors
                                )
                            )
                            // 11. SS
                            SequentialCardMetricPill(
                                label = selectedSsMetric.shortLabel,
                                value = formatSsSubMetric(selectedSsMetric, cardSsVal),
                                fg = colorForSubMetric(
                                    cardSsVal,
                                    selectedSsMetric == SsSubMetric.SCORE,
                                    selectedSsMetric == SsSubMetric.QOQ_CHANGE,
                                    marketColors
                                )
                            )
                            // 12. AR (cached Analyst Rating consensus, zero extra network calls)
                            val arSnap = AnalystRatingHub.resolve(analystRatings, item.symbol)
                            val nowAr = System.currentTimeMillis()
                            val arFresh = arSnap?.isFresh(nowAr) == true
                            val arStale = arSnap?.isStale(nowAr) == true
                            val (arFg, _) = analystRatingColors(
                                code = arSnap?.ratingCode,
                                isFresh = arFresh,
                                isEstimated = arSnap?.isEstimated == true,
                                isDark = isDarkRow,
                                marketColors = marketColors
                            )
                            val arLabelValue = when {
                                arFresh && arSnap != null && arSnap.isEstimated -> arSnap.ratingCode.estimatedBadgeLabel
                                arFresh && arSnap != null -> arSnap.ratingCode.badgeLabel
                                arStale -> "Stale"
                                else -> "—"
                            }
                            SequentialCardMetricPill(
                                label = "AR",
                                value = arLabelValue,
                                fg = arFg
                            )
                            // 13. SSA (leadership + attribute badges in canonical tail position)
                            if (displayBadges.isEmpty()) {
                                SequentialCardMetricPill(
                                    label = "SSA",
                                    value = "—",
                                    fg = marketColors.subtleText
                                )
                            } else {
                                displayBadges.forEach { badge ->
                                    val isGold = badge.contains("#1") || badge == "Sector Leader" || badge == "Industry Leader"
                                    val fg = if (isGold) {
                                        if (isDarkRow) Color(0xFFFBBF24) else Color(0xFFB45309)
                                    } else {
                                        marketColors.gain
                                    }
                                    SequentialCardMetricPill(
                                        label = "SSA",
                                        value = badge,
                                        fg = fg
                                    )
                                }
                            }
                        }

                        if (cardFooter != null) {
                            Spacer(modifier = Modifier.height(6.dp))
                            cardFooter(item)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ScoreTile(
    label: String,
    score: Int?,
    color: Color,
    modifier: Modifier = Modifier
) {
    val marketColors = LocalMarketColors.current
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = if (score != null) color.copy(alpha = 0.11f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
        border = BorderStroke(0.5.dp, if (score != null) color.copy(alpha = 0.25f) else marketColors.cardBorder.copy(alpha = 0.5f)),
        modifier = modifier
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(vertical = 3.dp, horizontal = 2.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp, fontWeight = FontWeight.SemiBold),
                color = marketColors.subtleText,
                maxLines = 1
            )
            Text(
                text = score?.toString() ?: "—",
                style = TabularPriceStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold),
                color = color,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun ScoreTextTile(
    label: String,
    value: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    val marketColors = LocalMarketColors.current
    val hasValue = value != "—"
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = if (hasValue) color.copy(alpha = 0.11f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
        border = BorderStroke(0.5.dp, if (hasValue) color.copy(alpha = 0.25f) else marketColors.cardBorder.copy(alpha = 0.5f)),
        modifier = modifier
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(vertical = 3.dp, horizontal = 2.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp, fontWeight = FontWeight.SemiBold),
                color = marketColors.subtleText,
                maxLines = 1
            )
            Text(
                text = value,
                style = TabularPriceStyle.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Bold),
                color = color,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun MetricInlineText(
    label: String,
    value: String,
    valueColor: Color
) {
    val marketColors = LocalMarketColors.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = "$label:",
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Medium),
            color = marketColors.subtleText,
            maxLines = 1,
            softWrap = false
        )
        Text(
            text = value,
            style = TabularPriceStyle.copy(fontSize = 9.5.sp, fontWeight = FontWeight.Bold),
            color = valueColor,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
private fun SequentialCardMetricPill(
    label: String,
    value: String,
    fg: Color,
    onClick: (() -> Unit)? = null
) {
    val marketColors = LocalMarketColors.current
    val isMissing = value == "—"
    val bg = if (isMissing) {
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
    } else {
        fg.copy(alpha = 0.14f)
    }
    val borderColor = if (isMissing) {
        marketColors.cardBorder.copy(alpha = 0.45f)
    } else {
        fg.copy(alpha = 0.38f)
    }
    val baseModifier = if (onClick != null) {
        Modifier
            .clip(RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
    } else {
        Modifier
    }
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = bg,
        border = BorderStroke(0.6.dp, borderColor),
        modifier = baseModifier
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            modifier = Modifier
                .heightIn(min = 20.dp)
                .padding(horizontal = 6.dp, vertical = 2.5.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 8.5.sp,
                    fontWeight = FontWeight.SemiBold
                ),
                color = if (isMissing) marketColors.subtleText else fg.copy(alpha = 0.85f),
                maxLines = 1,
                softWrap = false
            )
            Text(
                text = value,
                style = TabularPriceStyle.copy(
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Bold
                ),
                color = if (isMissing) marketColors.subtleText else fg,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun TinyCardPill(
    label: String,
    fg: Color,
    bg: Color
) {
    Surface(
        shape = RoundedCornerShape(4.dp),
        color = bg
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 8.5.sp,
                fontWeight = FontWeight.Bold
            ),
            color = fg,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.5.dp)
        )
    }
}
