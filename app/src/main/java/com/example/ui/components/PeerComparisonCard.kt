package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.ArrowDropUp
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CompareArrows
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.domain.model.PeerComparisonRow
import com.example.ui.theme.LocalMarketColors
import com.example.ui.theme.MarketColors
import com.example.ui.theme.TabularPriceStyle
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PeerComparisonCard(
    sector: String?,
    peers: List<PeerComparisonRow>,
    isLoading: Boolean,
    symbol: String,
    onSelectPeer: (String) -> Unit = {},
    initiallyExpanded: Boolean = true,
    watchlistSymbols: Set<String> = emptySet(),
    onToggleWatchlist: ((String) -> Unit)? = null,
    onRemovePeer: ((String) -> Unit)? = null,
    onAnalyzePeer: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val marketColors = LocalMarketColors.current
    val context = LocalContext.current
    val tableKey = "peer_comparison"
    remember(context) { TableColumnPreferences.ensureTableLoaded(context, tableKey) }
    val globalHidden by TableColumnPreferences.hiddenColumns.collectAsStateWithLifecycle()
    val globalOrder by TableColumnPreferences.columnOrder.collectAsStateWithLifecycle()
    val hiddenByTable by TableColumnPreferences.hiddenByTable.collectAsStateWithLifecycle()
    val orderByTable by TableColumnPreferences.orderByTable.collectAsStateWithLifecycle()
    val hiddenColumns = remember(hiddenByTable, globalHidden) {
        TableColumnPreferences.resolveHidden(tableKey, hiddenByTable, globalHidden)
    }
    val columnOrder = remember(orderByTable, globalOrder) {
        TableColumnPreferences.resolveOrder(tableKey, orderByTable, globalOrder)
    }
    val orderedPeerColumns = remember(columnOrder) {
        val fromOrder = columnOrder.filter { it.peerAllowed }
        if (fromOrder.size == CompactTableColumn.canonicalPeerColumns.size) fromOrder
        else CompactTableColumn.canonicalPeerColumns
    }
    val visiblePeerColumns = remember(orderedPeerColumns, hiddenColumns) {
        orderedPeerColumns.filter { it !in hiddenColumns }
    }
    val isCustomOrder = orderedPeerColumns != CompactTableColumn.canonicalPeerColumns
    var showColumnPicker by remember { mutableStateOf(false) }
    var hiddenPeerSymbols by remember(symbol) { mutableStateOf(emptySet<String>()) }
    var actionMenuPeerSymbol by remember(symbol) { mutableStateOf<String?>(null) }
    var showPeerSearch by rememberSaveable("peer_search_open_$symbol") { mutableStateOf(false) }
    var peerSearchQuery by rememberSaveable("peer_search_query_$symbol") { mutableStateOf("") }
    val normalizedWatchlist = remember(watchlistSymbols) {
        watchlistSymbols.map { it.trim().uppercase(Locale.US) }.toSet()
    }
    val hasBookmarkCol = onToggleWatchlist != null
    val peerLeftColWidth = 96.dp + 20.dp + 22.dp // Stock label + inline Search icon + compact Tune / MoreVert slot

    var expanded by rememberSaveable("peer_comparison_expanded_$symbol") {
        mutableStateOf(initiallyExpanded)
    }
    val competitorCount = peers.count {
        !it.isCurrentStock && it.symbol.trim().uppercase(Locale.US) !in hiddenPeerSymbols
    }
    val cleanSector = sector?.trim()?.takeIf { it.isNotBlank() && !it.equals("Unknown", ignoreCase = true) }

    val atomicSnapshot by com.example.data.repository.AtomicMarketSnapshotHub.snapshot.collectAsStateWithLifecycle()
    val unifiedScores = atomicSnapshot.unifiedScores
    val hubScores = atomicSnapshot.hubScores
    val vgResults = atomicSnapshot.vgResults
    val liveQuotes = atomicSnapshot.liveQuotes
    val ranges52W = atomicSnapshot.ranges52W
    val liveUvgMap by com.example.data.repository.UnifiedVolumeGainerEngine.snapshots.collectAsStateWithLifecycle()
    val mvgMap = atomicSnapshot.mvgResults
    val uvgMap = remember(liveUvgMap, atomicSnapshot.unifiedVgResults) {
        when {
            liveUvgMap.isEmpty() -> atomicSnapshot.unifiedVgResults
            atomicSnapshot.unifiedVgResults.isEmpty() -> liveUvgMap
            else -> atomicSnapshot.unifiedVgResults + liveUvgMap
        }
    }
    val peerSymbols = remember(peers) { peers.map { it.symbol }.distinct() }
    androidx.compose.runtime.LaunchedEffect(peerSymbols, context) {
        if (peerSymbols.isNotEmpty()) {
            val app = com.example.GrowApplication.from(context)
            app?.marketRepository?.hydrateUvgeFromCachedCandles(peerSymbols)
            kotlinx.coroutines.withContext(Dispatchers.IO) {
                runCatching {
                    app?.enrichmentRepository?.fetchLiveAnalystRatingsBatch(
                        symbols = peerSymbols,
                        maxConcurrency = 3,
                        maxBatchSize = 20,
                        forceRefresh = false
                    )
                }
            }
        }
    }
    val store = remember(context) { com.example.data.local.FastLocalStateStore(context.applicationContext) }
    androidx.compose.runtime.LaunchedEffect(store) {
        com.example.data.repository.UnifiedVolumeGainerEngine.attachPreferencesStore(store)
        com.example.data.repository.AnalystRatingHub.attachPreferencesStore(store)
    }
    val analystRatings by com.example.data.repository.AnalystRatingHub.ratings.collectAsStateWithLifecycle()
    val refreshingArSymbols by com.example.data.repository.AnalystRatingHub.refreshingSymbols.collectAsStateWithLifecycle()
    val peerScope = rememberCoroutineScope()
    val (selectedTsTimeframe, onSelectTsTimeframe) = rememberPersistedTableTsTimeframe(
        tabKey = tableKey,
        defaultTimeframe = com.example.domain.model.ChartTimeframe.M15
    )
    val selectedVgTimeframe by com.example.data.repository.UnifiedVolumeGainerEngine.globalTimeframe
        .collectAsStateWithLifecycle()
    val (selectedFsMetric, onSelectFsMetric) = rememberPersistedFsSubMetric(tableKey)
    val (selectedMsMetric, onSelectMsMetric) = rememberPersistedMsSubMetric(tableKey)
    val (selectedRsMetric, onSelectRsMetric) = rememberPersistedRsSubMetric(tableKey)
    val (selectedSsMetric, onSelectSsMetric) = rememberPersistedSsSubMetric(tableKey)
    var showTsTimeframeMenu by remember { mutableStateOf(false) }
    var showVgTimeframeMenu by remember { mutableStateOf(false) }
    var sortPeerCol by rememberSaveable("peer_sort_col_$symbol") {
        mutableStateOf(CompactTableSortCol.TOTAL)
    }
    var sortPeerAsc by rememberSaveable("peer_sort_asc_$symbol") { mutableStateOf(false) }
    fun onTapPeerSort(col: CompactTableSortCol) {
        if (sortPeerCol == col) {
            sortPeerAsc = !sortPeerAsc
        } else {
            sortPeerCol = col
            sortPeerAsc = col == CompactTableSortCol.SYMBOL
        }
    }
    val horizontalScrollState = rememberScrollState()
    val isDarkTheme = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val gearAccent = if (isDarkTheme) Color(0xFF2DD4BF) else Color(0xFF0F766E)
    val gearActive = hiddenColumns.any { it.peerAllowed } || isCustomOrder

    var resolvedPeers by remember(symbol) { mutableStateOf(peers.distinctBy { it.symbol }) }
    androidx.compose.runtime.LaunchedEffect(
        peers,
        peerSearchQuery,
        unifiedScores,
        hubScores,
        vgResults,
        liveQuotes,
        ranges52W,
        uvgMap,
        mvgMap,
        sortPeerCol,
        sortPeerAsc,
        selectedTsTimeframe,
        selectedVgTimeframe,
        selectedFsMetric,
        selectedMsMetric,
        selectedRsMetric,
        selectedSsMetric,
        hiddenPeerSymbols,
        analystRatings
    ) {
        val computed = kotlinx.coroutines.withContext(Dispatchers.Default) {
            val q = peerSearchQuery.trim()
            val mapped = peers
                .distinctBy { it.symbol }
                .filter { it.isCurrentStock || it.symbol.trim().uppercase(Locale.US) !in hiddenPeerSymbols }
                .filter { row ->
                    if (q.isEmpty()) true
                    else row.ticker.contains(q, ignoreCase = true) ||
                        row.symbol.contains(q, ignoreCase = true) ||
                        row.companyName.contains(q, ignoreCase = true)
                }
                .map { row ->
                    val u = com.example.domain.indicator.UnifiedScoreEngine.resolve(unifiedScores, row.symbol)
                    val live = com.example.data.repository.QuoteHub.resolveLiveSnapshot(liveQuotes, row.symbol)
                    val range = com.example.data.repository.AtomicMarketSnapshotHub.resolve52WeekRange(ranges52W, row.symbol)
                    val ltp = live?.ltp?.takeIf { it.isFinite() && it > 0.0 }
                    val nextDown52 = row.downFrom52WHighPct?.takeIf { it.isFinite() }
                        ?: if (ltp != null && range != null && range.high52W > 0.0) {
                            (((range.high52W - ltp) / range.high52W) * 100.0).coerceAtLeast(0.0)
                        } else null
                    val nextUp52 = row.upFrom52WLowPct?.takeIf { it.isFinite() }
                        ?: if (ltp != null && range != null && range.low52W > 0.0) {
                            (((ltp - range.low52W) / range.low52W) * 100.0).coerceAtLeast(0.0)
                        } else null
                    val tsHub = com.example.data.repository.TechnicalScoreHub.resolve(hubScores, row.symbol, selectedTsTimeframe)?.score
                    row.copy(
                        changePct = live?.changePct?.takeIf { it.isFinite() } ?: row.changePct,
                        volumeChangePct = live?.vgPct?.takeIf { it.isFinite() } ?: row.volumeChangePct,
                        downFrom52WHighPct = nextDown52,
                        upFrom52WLowPct = nextUp52,
                        technicalScore = tsHub ?: u?.tsScore ?: row.technicalScore,
                        fundamentalScore = u?.fsScore ?: row.fundamentalScore,
                        returnScore = u?.rsScore ?: row.returnScore,
                        shareholdingScore = u?.ssScore ?: row.shareholdingScore,
                        marginScore = u?.msScore ?: row.marginScore,
                        fPercent = u?.ssSummary?.pdfQoqPct?.takeIf { it.isFinite() } ?: row.fPercent,
                        totalScore = u?.totalScore ?: row.totalScore
                    )
                }
            fun sortKey(row: PeerComparisonRow): Double? {
                val u = com.example.domain.indicator.UnifiedScoreEngine.resolve(unifiedScores, row.symbol)
                return when (sortPeerCol) {
                    CompactTableSortCol.CHG -> row.changePct?.takeIf { it.isFinite() }
                    CompactTableSortCol.TS -> row.technicalScore.toDouble()
                    CompactTableSortCol.VG -> com.example.data.repository.MasterVolumeGainerHub.resolve(
                        mvgMap,
                        row.symbol,
                        com.example.domain.indicator.MvgTimeframe.fromLabel(selectedVgTimeframe.key)
                            ?: com.example.domain.indicator.MvgTimeframe.M15
                    )?.score?.toDouble()
                    CompactTableSortCol.VOL_PCT -> com.example.data.repository.VolumeGainerEngine
                        .resolve(vgResults, row.symbol)?.changePercentFor(com.example.data.repository.VolumeGainerMetric.PREV)
                        ?.takeIf { it.isFinite() } ?: row.volumeChangePct?.takeIf { it.isFinite() }
                    CompactTableSortCol.HIGH_52W_DOWN -> row.downFrom52WHighPct?.takeIf { it.isFinite() }
                    CompactTableSortCol.LOW_52W_UP -> row.upFrom52WLowPct?.takeIf { it.isFinite() }
                    CompactTableSortCol.TOTAL -> row.totalScore?.toDouble()
                    CompactTableSortCol.FS -> resolveFsSubMetricValue(
                        metric = selectedFsMetric,
                        scores = u,
                        fallbackFs = row.fundamentalScore,
                        fallbackRoe = row.roePct,
                        fallbackRoce = row.rocePct,
                        fallbackPe = row.peRatio,
                        fallbackProfitGrowth = row.yoyGrowthPct,
                        fallbackMarketCapCr = row.marketCapCr
                    )
                    CompactTableSortCol.MS -> resolveMsSubMetricValue(
                        metric = selectedMsMetric,
                        scores = u,
                        fallbackMs = row.marginScore,
                        fallbackMarginDelta = row.marginDeltaPct
                    )
                    CompactTableSortCol.RS -> resolveRsSubMetricValue(
                        metric = selectedRsMetric,
                        scores = u,
                        fallbackRs = row.returnScore
                    )
                    CompactTableSortCol.SS -> resolveSsSubMetricValue(
                        metric = selectedSsMetric,
                        scores = u,
                        fallbackSs = row.shareholdingScore,
                        fallbackFPct = row.fPercent
                    )
                    CompactTableSortCol.AR -> com.example.data.repository.AnalystRatingHub
                        .resolveFreshForSort(analystRatings, row.symbol)?.sortScore()
                    else -> row.totalScore?.toDouble()
                }
            }
            if (sortPeerCol == CompactTableSortCol.SYMBOL) {
                mapped.sortedWith(
                    if (sortPeerAsc) compareBy { it.ticker.uppercase(Locale.US) }
                    else compareByDescending { it.ticker.uppercase(Locale.US) }
                )
            } else {
                mapped.sortedWith(
                    compareBy<PeerComparisonRow> { sortKey(it) == null }
                        .thenComparing(
                            if (sortPeerAsc) compareBy { sortKey(it) ?: 0.0 }
                            else compareByDescending { sortKey(it) ?: 0.0 }
                        )
                )
            }
        }
        resolvedPeers = computed
    }
    val maxTs = resolvedPeers.maxOfOrNull { it.technicalScore }
    val maxFs = resolvedPeers.maxOfOrNull { it.fundamentalScore }
    val maxRs = resolvedPeers.mapNotNull { it.returnScore }.maxOrNull()
    val maxF = resolvedPeers.mapNotNull { it.fPercent }.maxOrNull()
    val maxSs = resolvedPeers.mapNotNull { it.shareholdingScore }.maxOrNull()
    val maxMs = resolvedPeers.mapNotNull { it.marginScore }.maxOrNull()
    val maxTot = resolvedPeers.mapNotNull { it.totalScore }.maxOrNull()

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
                            competitorCount > 0 -> "Ranked by TOT (TS, FS, MS, RS+Bench, SS)"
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
                    val peerIndustry = peers.firstOrNull { it.isCurrentStock }?.industry
                        ?.trim()
                        ?.takeIf { it.isNotBlank() && !it.equals("Unknown", ignoreCase = true) }
                        ?: peers.firstOrNull()?.industry?.trim()?.takeIf { it.isNotBlank() && !it.equals("Unknown", ignoreCase = true) }
                    val groupBadgeLabel = when {
                        cleanSector != null && peerIndustry != null && !peerIndustry.equals(cleanSector, ignoreCase = true) ->
                            "$cleanSector • $peerIndustry"
                        cleanSector != null -> cleanSector
                        peerIndustry != null -> peerIndustry
                        else -> null
                    }
                    if (groupBadgeLabel != null) {
                        Surface(
                            shape = RoundedCornerShape(7.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f),
                            border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f))
                        ) {
                            Text(
                                text = groupBadgeLabel,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 9.5.sp,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.5.dp)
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
                                // Pinned Stock column + horizontally scrollable canonical sequence: TOT | TS | MAS | FS | MS | RS | SS | F%
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                                        .padding(vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier
                                            .width(peerLeftColWidth)
                                            .padding(start = 6.dp, end = 2.dp)
                                    ) {
                                        Text(
                                            text = "Stock",
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold
                                            ),
                                            color = tableSymbolHeaderColor(isDarkTheme),
                                            maxLines = 1,
                                            softWrap = false,
                                            modifier = Modifier
                                                .weight(1f)
                                                .padding(start = 2.dp, end = 2.dp)
                                        )
                                        Box(
                                            contentAlignment = Alignment.Center,
                                            modifier = Modifier
                                                .size(20.dp)
                                                .clip(RoundedCornerShape(4.dp))
                                                .clickable {
                                                    showPeerSearch = !showPeerSearch
                                                    if (!showPeerSearch) peerSearchQuery = ""
                                                }
                                                .testTag("peer_symbol_search_button")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Search,
                                                contentDescription = "Search peer symbol or company",
                                                tint = if (showPeerSearch || peerSearchQuery.isNotBlank()) {
                                                    MaterialTheme.colorScheme.primary
                                                } else {
                                                    marketColors.subtleText
                                                },
                                                modifier = Modifier.size(13.dp)
                                            )
                                        }
                                        Box(
                                            contentAlignment = Alignment.Center,
                                            modifier = Modifier
                                                .size(22.dp)
                                                .clip(RoundedCornerShape(4.dp))
                                                .clickable { showColumnPicker = true }
                                                .testTag("peer_columns_settings_button")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Tune,
                                                contentDescription = "Customize peer columns",
                                                tint = if (gearActive) gearAccent else marketColors.subtleText,
                                                modifier = Modifier.size(13.5.dp)
                                            )
                                        }
                                    }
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
                                        visiblePeerColumns.forEach { col ->
                                            val colTint = tableColumnHeaderColor(col, isDarkTheme)
                                            when (col) {
                                                CompactTableColumn.CHG_1D -> CompactSortHeader(
                                                    label = "D%",
                                                    modifier = Modifier.width(54.dp),
                                                    active = sortPeerCol == CompactTableSortCol.CHG,
                                                    ascending = sortPeerAsc,
                                                    accentColor = colTint
                                                ) { onTapPeerSort(CompactTableSortCol.CHG) }
                                                CompactTableColumn.TS -> {
                                                    Box(
                                                        modifier = Modifier.width(62.dp),
                                                        contentAlignment = Alignment.CenterEnd
                                                    ) {
                                                        Row(
                                                            horizontalArrangement = Arrangement.End,
                                                            verticalAlignment = Alignment.CenterVertically,
                                                            modifier = Modifier
                                                                .fillMaxWidth()
                                                                .clip(RoundedCornerShape(4.dp))
                                                                .clickable { showTsTimeframeMenu = true }
                                                                .padding(horizontal = 2.dp, vertical = 2.dp)
                                                                .testTag("peer_ts_tf_header")
                                                        ) {
                                                            Text(
                                                                text = "TS(${selectedTsTimeframe.compactTableLabel()})",
                                                                style = MaterialTheme.typography.labelSmall.copy(
                                                                    fontSize = 10.sp,
                                                                    fontWeight = FontWeight.Bold
                                                                ),
                                                                color = colTint,
                                                                maxLines = 1,
                                                                softWrap = false
                                                            )
                                                            Icon(
                                                                imageVector = Icons.Rounded.ArrowDropDown,
                                                                contentDescription = "Select TS timeframe",
                                                                tint = colTint,
                                                                modifier = Modifier.size(13.dp)
                                                            )
                                                        }
                                                        DropdownMenu(
                                                            expanded = showTsTimeframeMenu,
                                                            onDismissRequest = { showTsTimeframeMenu = false }
                                                        ) {
                                                            DropdownMenuItem(
                                                                text = {
                                                                    Text(
                                                                        text = "Sort by TS (${selectedTsTimeframe.compactTableLabel()}) ${if (sortPeerCol == CompactTableSortCol.TS && sortPeerAsc) "↑" else "↓"}",
                                                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                                                        color = if (sortPeerCol == CompactTableSortCol.TS) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                                                    )
                                                                },
                                                                onClick = {
                                                                    onTapPeerSort(CompactTableSortCol.TS)
                                                                    showTsTimeframeMenu = false
                                                                }
                                                            )
                                                            HorizontalDivider()
                                                            com.example.domain.model.ChartTimeframe.entries.forEach { tf ->
                                                                val isSelected = tf == selectedTsTimeframe
                                                                DropdownMenuItem(
                                                                    text = {
                                                                        Text(
                                                                            text = "TS (${tf.compactTableLabel()})",
                                                                            style = MaterialTheme.typography.bodySmall.copy(
                                                                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                                                            ),
                                                                            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                                                        )
                                                                    },
                                                                    trailingIcon = if (isSelected) {
                                                                        { Icon(Icons.Rounded.Check, contentDescription = "Selected", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(15.dp)) }
                                                                    } else null,
                                                                    onClick = {
                                                                        onSelectTsTimeframe(tf)
                                                                        sortPeerCol = CompactTableSortCol.TS
                                                                        sortPeerAsc = false
                                                                        showTsTimeframeMenu = false
                                                                    }
                                                                )
                                                            }
                                                        }
                                                    }
                                                }
                                                CompactTableColumn.VG -> {
                                                    Box(
                                                        modifier = Modifier.width(64.dp),
                                                        contentAlignment = Alignment.CenterEnd
                                                    ) {
                                                        Row(
                                                            horizontalArrangement = Arrangement.End,
                                                            verticalAlignment = Alignment.CenterVertically,
                                                            modifier = Modifier
                                                                .fillMaxWidth()
                                                                .clip(RoundedCornerShape(4.dp))
                                                                .clickable { showVgTimeframeMenu = true }
                                                                .padding(horizontal = 2.dp, vertical = 2.dp)
                                                                .testTag("peer_vg_tf_header")
                                                        ) {
                                                            Text(
                                                                text = "MVG(${selectedVgTimeframe.dropdownLabel})",
                                                                style = MaterialTheme.typography.labelSmall.copy(
                                                                    fontSize = 10.sp,
                                                                    fontWeight = FontWeight.Bold
                                                                ),
                                                                color = colTint,
                                                                maxLines = 1,
                                                                softWrap = false
                                                            )
                                                            Icon(
                                                                imageVector = Icons.Rounded.ArrowDropDown,
                                                                contentDescription = "Select MVG timeframe",
                                                                tint = colTint,
                                                                modifier = Modifier.size(13.dp)
                                                            )
                                                        }
                                                        DropdownMenu(
                                                            expanded = showVgTimeframeMenu,
                                                            onDismissRequest = { showVgTimeframeMenu = false }
                                                        ) {
                                                            DropdownMenuItem(
                                                                text = {
                                                                    Text(
                                                                        text = "Sort by MVG (${selectedVgTimeframe.dropdownLabel}) ${if (sortPeerCol == CompactTableSortCol.VG && sortPeerAsc) "↑" else "↓"}",
                                                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                                                        color = if (sortPeerCol == CompactTableSortCol.VG) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                                                    )
                                                                },
                                                                trailingIcon = {
                                                                    Icon(
                                                                        imageVector = if (sortPeerCol == CompactTableSortCol.VG && sortPeerAsc) Icons.Rounded.ArrowDropUp else Icons.Rounded.ArrowDropDown,
                                                                        contentDescription = null,
                                                                        tint = if (sortPeerCol == CompactTableSortCol.VG) MaterialTheme.colorScheme.primary else marketColors.subtleText
                                                                    )
                                                                },
                                                                onClick = {
                                                                    onTapPeerSort(CompactTableSortCol.VG)
                                                                    showVgTimeframeMenu = false
                                                                },
                                                                modifier = Modifier.testTag("peer_vg_tf_sort_action")
                                                            )
                                                            HorizontalDivider()
                                                            com.example.data.repository.VgTimeframe.entries.forEach { tf ->
                                                                val isSelected = tf == selectedVgTimeframe
                                                                DropdownMenuItem(
                                                                    text = {
                                                                        Text(
                                                                            text = "MVG (${tf.dropdownLabel})",
                                                                            style = MaterialTheme.typography.bodySmall.copy(
                                                                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                                                            ),
                                                                            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                                                        )
                                                                    },
                                                                    trailingIcon = if (isSelected) {
                                                                        {
                                                                            Icon(
                                                                                imageVector = Icons.Rounded.Check,
                                                                                contentDescription = "Selected",
                                                                                tint = MaterialTheme.colorScheme.primary,
                                                                                modifier = Modifier.size(15.dp)
                                                                            )
                                                                        }
                                                                    } else null,
                                                                    onClick = {
                                                                        com.example.data.repository.UnifiedVolumeGainerEngine.setGlobalTimeframe(tf, store)
                                                                        com.example.domain.indicator.MvgTimeframe.fromLabel(tf.key)?.let { mvgTf ->
                                                                            com.example.data.repository.MasterVolumeGainerHub.setGlobalTimeframe(mvgTf, store)
                                                                        }
                                                                        store.saveTableVgTimeframe(tableKey, tf.name)
                                                                        sortPeerCol = CompactTableSortCol.VG
                                                                        sortPeerAsc = false
                                                                        showVgTimeframeMenu = false
                                                                    },
                                                                    modifier = Modifier.testTag("peer_vg_tf_${tf.dropdownLabel.lowercase(Locale.US)}")
                                                                )
                                                            }
                                                        }
                                                    }
                                                }
                                                CompactTableColumn.VOL_PCT -> CompactSortHeader(
                                                    label = "VG%",
                                                    modifier = Modifier.width(56.dp),
                                                    active = sortPeerCol == CompactTableSortCol.VOL_PCT,
                                                    ascending = sortPeerAsc,
                                                    accentColor = colTint
                                                ) { onTapPeerSort(CompactTableSortCol.VOL_PCT) }
                                                CompactTableColumn.HIGH_52W -> CompactSortHeader(
                                                    label = "H%",
                                                    modifier = Modifier.width(52.dp),
                                                    active = sortPeerCol == CompactTableSortCol.HIGH_52W_DOWN,
                                                    ascending = sortPeerAsc,
                                                    accentColor = colTint
                                                ) { onTapPeerSort(CompactTableSortCol.HIGH_52W_DOWN) }
                                                CompactTableColumn.LOW_52W -> CompactSortHeader(
                                                    label = "L%",
                                                    modifier = Modifier.width(52.dp),
                                                    active = sortPeerCol == CompactTableSortCol.LOW_52W_UP,
                                                    ascending = sortPeerAsc,
                                                    accentColor = colTint
                                                ) { onTapPeerSort(CompactTableSortCol.LOW_52W_UP) }
                                                CompactTableColumn.TOTAL -> CompactSortHeader(
                                                    label = "OSS",
                                                    modifier = Modifier.width(48.dp),
                                                    active = sortPeerCol == CompactTableSortCol.TOTAL,
                                                    ascending = sortPeerAsc,
                                                    accentColor = colTint
                                                ) { onTapPeerSort(CompactTableSortCol.TOTAL) }
                                                CompactTableColumn.FS -> SubMetricHeaderDropdown(
                                                    headerLabel = selectedFsMetric.shortLabel,
                                                    active = sortPeerCol == CompactTableSortCol.FS,
                                                    ascending = sortPeerAsc,
                                                    accentColor = colTint,
                                                    entries = FsSubMetric.entries,
                                                    selectedEntry = selectedFsMetric,
                                                    menuLabelOf = { it.menuLabel },
                                                    testTagPrefix = "peer_fs",
                                                    modifier = Modifier.width(56.dp),
                                                    onToggleSort = { onTapPeerSort(CompactTableSortCol.FS) },
                                                    onSelectEntry = { m ->
                                                        onSelectFsMetric(m)
                                                        sortPeerCol = CompactTableSortCol.FS
                                                        sortPeerAsc = false
                                                    }
                                                )
                                                CompactTableColumn.MS -> SubMetricHeaderDropdown(
                                                    headerLabel = selectedMsMetric.shortLabel,
                                                    active = sortPeerCol == CompactTableSortCol.MS,
                                                    ascending = sortPeerAsc,
                                                    accentColor = colTint,
                                                    entries = MsSubMetric.entries,
                                                    selectedEntry = selectedMsMetric,
                                                    menuLabelOf = { it.menuLabel },
                                                    testTagPrefix = "peer_ms",
                                                    modifier = Modifier.width(56.dp),
                                                    onToggleSort = { onTapPeerSort(CompactTableSortCol.MS) },
                                                    onSelectEntry = { m ->
                                                        onSelectMsMetric(m)
                                                        sortPeerCol = CompactTableSortCol.MS
                                                        sortPeerAsc = false
                                                    }
                                                )
                                                CompactTableColumn.RS -> SubMetricHeaderDropdown(
                                                    headerLabel = selectedRsMetric.shortLabel,
                                                    active = sortPeerCol == CompactTableSortCol.RS,
                                                    ascending = sortPeerAsc,
                                                    accentColor = colTint,
                                                    entries = RsSubMetric.entries,
                                                    selectedEntry = selectedRsMetric,
                                                    menuLabelOf = { it.menuLabel },
                                                    testTagPrefix = "peer_rs",
                                                    modifier = Modifier.width(56.dp),
                                                    onToggleSort = { onTapPeerSort(CompactTableSortCol.RS) },
                                                    onSelectEntry = { m ->
                                                        onSelectRsMetric(m)
                                                        sortPeerCol = CompactTableSortCol.RS
                                                        sortPeerAsc = false
                                                    }
                                                )
                                                CompactTableColumn.SS -> SubMetricHeaderDropdown(
                                                    headerLabel = selectedSsMetric.shortLabel,
                                                    active = sortPeerCol == CompactTableSortCol.SS,
                                                    ascending = sortPeerAsc,
                                                    accentColor = colTint,
                                                    entries = SsSubMetric.entries,
                                                    selectedEntry = selectedSsMetric,
                                                    menuLabelOf = { it.menuLabel },
                                                    testTagPrefix = "peer_ss",
                                                    modifier = Modifier.width(56.dp),
                                                    onToggleSort = { onTapPeerSort(CompactTableSortCol.SS) },
                                                    onSelectEntry = { m ->
                                                        onSelectSsMetric(m)
                                                        sortPeerCol = CompactTableSortCol.SS
                                                        sortPeerAsc = false
                                                    }
                                                )
                                                CompactTableColumn.AR -> CompactSortHeader(
                                                    label = "AR",
                                                    modifier = Modifier
                                                        .width(54.dp)
                                                        .testTag("peer_table_header_ar"),
                                                    active = sortPeerCol == CompactTableSortCol.AR,
                                                    ascending = sortPeerAsc,
                                                    accentColor = colTint
                                                ) { onTapPeerSort(CompactTableSortCol.AR) }
                                                CompactTableColumn.LEADERSHIP -> PeerHeaderCol("SSA", Modifier.width(124.dp), colTint)
                                                else -> Unit
                                            }
                                        }
                                        IconButton(
                                            onClick = { showColumnPicker = true },
                                            modifier = Modifier.testTag("peer_table_add_col_button")
                                        ) {
                                            Surface(
                                                shape = RoundedCornerShape(6.dp),
                                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                                                border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                                                modifier = Modifier.size(22.dp)
                                            ) {
                                                Box(contentAlignment = Alignment.Center) {
                                                    Icon(
                                                        imageVector = Icons.Rounded.Add,
                                                        contentDescription = "Add or customize peer columns",
                                                        tint = MaterialTheme.colorScheme.primary,
                                                        modifier = Modifier.size(15.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }

                                AnimatedVisibility(visible = showPeerSearch) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .background(MaterialTheme.colorScheme.surface)
                                            .padding(horizontal = 8.dp, vertical = 5.dp)
                                            .testTag("peer_symbol_search_bar")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Search,
                                            contentDescription = null,
                                            tint = marketColors.subtleText,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Box(modifier = Modifier.weight(1f)) {
                                            if (peerSearchQuery.isEmpty()) {
                                                Text(
                                                    text = "Filter peer symbol or company...",
                                                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                                                    color = marketColors.subtleText,
                                                    maxLines = 1
                                                )
                                            }
                                            BasicTextField(
                                                value = peerSearchQuery,
                                                onValueChange = { peerSearchQuery = it },
                                                singleLine = true,
                                                textStyle = MaterialTheme.typography.bodySmall.copy(
                                                    fontSize = 11.5.sp,
                                                    color = MaterialTheme.colorScheme.onSurface
                                                ),
                                                cursorBrush = androidx.compose.ui.graphics.SolidColor(MaterialTheme.colorScheme.primary),
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .testTag("peer_symbol_search_input")
                                            )
                                        }
                                        Box(
                                            contentAlignment = Alignment.Center,
                                            modifier = Modifier
                                                .size(22.dp)
                                                .clip(RoundedCornerShape(4.dp))
                                                .clickable {
                                                    if (peerSearchQuery.isNotEmpty()) {
                                                        peerSearchQuery = ""
                                                    } else {
                                                        showPeerSearch = false
                                                    }
                                                }
                                                .testTag("peer_symbol_search_close")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Close,
                                                contentDescription = "Clear or close peer search",
                                                tint = marketColors.subtleText,
                                                modifier = Modifier.size(13.5.dp)
                                            )
                                        }
                                    }
                                }

                                resolvedPeers.distinctBy { it.symbol }.forEachIndexed { index, row ->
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
                                        // Pinned Stock column + single straight-aligned MoreVert menu slot
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier
                                                .width(peerLeftColWidth)
                                                .padding(start = 6.dp, end = 2.dp)
                                        ) {
                                            Column(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .padding(start = 2.dp, end = 2.dp, top = 5.dp, bottom = 5.dp)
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
                                                        fontSize = 8.5.sp,
                                                        lineHeight = 10.5.sp
                                                    ),
                                                    color = marketColors.subtleText,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            val canDeletePeer = !row.isCurrentStock
                                            val hasPeerActions = hasBookmarkCol || onAnalyzePeer != null || canDeletePeer
                                            Box(
                                                contentAlignment = Alignment.Center,
                                                modifier = Modifier.width(22.dp)
                                            ) {
                                                if (hasPeerActions) {
                                                    val normSym = row.symbol.trim().uppercase(Locale.US)
                                                    val isBm = normSym in normalizedWatchlist ||
                                                        row.ticker.trim().uppercase(Locale.US) in normalizedWatchlist
                                                    val isMenuOpen = actionMenuPeerSymbol == row.symbol
                                                    Box(
                                                        contentAlignment = Alignment.Center,
                                                        modifier = Modifier
                                                            .size(22.dp)
                                                            .clip(RoundedCornerShape(4.dp))
                                                            .clickable { actionMenuPeerSymbol = row.symbol }
                                                            .testTag("peer_more_${row.ticker.lowercase(Locale.US)}")
                                                    ) {
                                                        Icon(
                                                            imageVector = Icons.Rounded.MoreVert,
                                                            contentDescription = "Actions for ${row.ticker}",
                                                            tint = if (isMenuOpen) {
                                                                MaterialTheme.colorScheme.primary
                                                            } else {
                                                                marketColors.subtleText.copy(alpha = 0.85f)
                                                            },
                                                            modifier = Modifier.size(13.5.dp)
                                                        )
                                                    }
                                                    DropdownMenu(
                                                        expanded = isMenuOpen,
                                                        onDismissRequest = { actionMenuPeerSymbol = null },
                                                        containerColor = MaterialTheme.colorScheme.surface,
                                                        shape = RoundedCornerShape(10.dp),
                                                        shadowElevation = 6.dp,
                                                        border = BorderStroke(0.75.dp, marketColors.cardBorder)
                                                    ) {
                                                        if (hasBookmarkCol) {
                                                            DropdownMenuItem(
                                                                text = {
                                                                    Text(
                                                                        text = if (isBm) "Remove from Watchlist" else "Add to Watchlist",
                                                                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                                                        color = MaterialTheme.colorScheme.onSurface
                                                                    )
                                                                },
                                                                leadingIcon = {
                                                                    Icon(
                                                                        imageVector = if (isBm) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                                                                        contentDescription = null,
                                                                        tint = if (isBm) MaterialTheme.colorScheme.primary else marketColors.subtleText,
                                                                        modifier = Modifier.size(16.dp)
                                                                    )
                                                                },
                                                                onClick = {
                                                                    actionMenuPeerSymbol = null
                                                                    onToggleWatchlist?.invoke(row.symbol)
                                                                },
                                                                modifier = Modifier.testTag("peer_bookmark_${row.ticker.lowercase(Locale.US)}")
                                                            )
                                                        }
                                                        if (onAnalyzePeer != null) {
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
                                                                    actionMenuPeerSymbol = null
                                                                    onAnalyzePeer(row.symbol)
                                                                },
                                                                modifier = Modifier.testTag("peer_analyze_${row.ticker.lowercase(Locale.US)}")
                                                            )
                                                        }
                                                        if (canDeletePeer) {
                                                            if (hasBookmarkCol || onAnalyzePeer != null) {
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
                                                                    actionMenuPeerSymbol = null
                                                                    hiddenPeerSymbols = hiddenPeerSymbols + normSym
                                                                    onRemovePeer?.invoke(row.symbol)
                                                                },
                                                                modifier = Modifier.testTag("peer_delete_${row.ticker.lowercase(Locale.US)}")
                                                            )
                                                        }
                                                    }
                                                }
                                            }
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
                                            val peerScores = com.example.domain.indicator.UnifiedScoreEngine.resolve(unifiedScores, row.symbol)
                                            visiblePeerColumns.forEach { col ->
                                                when (col) {
                                                    CompactTableColumn.CHG_1D -> {
                                                        val chg = row.changePct?.takeIf { it.isFinite() }
                                                        CompactValueCell(
                                                            text = chg?.let { Formatters.formatSignedPercent(it) } ?: "—",
                                                            color = when {
                                                                chg == null -> marketColors.subtleText
                                                                chg >= 0.0 -> marketColors.gain
                                                                else -> marketColors.loss
                                                            },
                                                            modifier = Modifier.width(54.dp)
                                                        )
                                                    }
                                                    CompactTableColumn.TS -> PeerScoreBadgeCell(
                                                        score = row.technicalScore,
                                                        isLeader = maxTs != null && row.technicalScore == maxTs && row.technicalScore >= 55,
                                                        isLoading = false,
                                                        marketColors = marketColors,
                                                        modifier = Modifier.width(62.dp)
                                                    )
                                                    CompactTableColumn.VG -> {
                                                        val mvgTf = com.example.domain.indicator.MvgTimeframe.fromLabel(selectedVgTimeframe.key)
                                                            ?: com.example.domain.indicator.MvgTimeframe.M15
                                                        val mvgRes = com.example.data.repository.MasterVolumeGainerHub
                                                            .resolve(mvgMap, row.symbol, mvgTf)
                                                        val sc = mvgRes?.score
                                                        val (fg, bg) = mvgPressureColors(mvgRes?.pressureStatus, marketColors, isDarkTheme)
                                                        Box(
                                                            contentAlignment = Alignment.CenterEnd,
                                                            modifier = Modifier
                                                                .width(64.dp)
                                                                .testTag("peer_vg_cell_${row.ticker.lowercase(Locale.US)}")
                                                        ) {
                                                            Surface(shape = RoundedCornerShape(4.dp), color = bg) {
                                                                Text(
                                                                    text = com.example.data.repository.MasterVolumeGainerHub.formatScore(sc),
                                                                    style = TabularPriceStyle.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Bold),
                                                                    color = fg,
                                                                    maxLines = 1,
                                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                                )
                                                            }
                                                        }
                                                    }
                                                    CompactTableColumn.VOL_PCT -> {
                                                        val volPct = com.example.data.repository.VolumeGainerEngine
                                                            .resolve(vgResults, row.symbol)
                                                            ?.changePercentFor(com.example.data.repository.VolumeGainerMetric.PREV)
                                                            ?.takeIf { it.isFinite() } ?: row.volumeChangePct?.takeIf { it.isFinite() }
                                                        CompactValueCell(
                                                            text = com.example.data.repository.VolumeGainerEngine.formatCompactPercent(volPct),
                                                            color = when {
                                                                volPct == null -> marketColors.subtleText
                                                                volPct >= 50.0 -> marketColors.strongGain
                                                                volPct > 0.0 -> marketColors.gain
                                                                volPct < 0.0 -> marketColors.loss
                                                                else -> marketColors.subtleText
                                                            },
                                                            modifier = Modifier.width(56.dp)
                                                        )
                                                    }
                                                    CompactTableColumn.HIGH_52W -> CompactValueCell(
                                                        text = formatCompact52WDownPercent(row.downFrom52WHighPct),
                                                        color = if ((row.downFrom52WHighPct ?: 0.0) > 5.0) marketColors.gain else marketColors.subtleText,
                                                        modifier = Modifier.width(52.dp)
                                                    )
                                                    CompactTableColumn.LOW_52W -> CompactValueCell(
                                                        text = formatCompact52WUpPercent(row.upFrom52WLowPct),
                                                        color = if ((row.upFrom52WLowPct ?: 0.0) > 15.0) marketColors.gain else marketColors.subtleText,
                                                        modifier = Modifier.width(52.dp)
                                                    )
                                                    CompactTableColumn.TOTAL -> PeerScoreBadgeCell(
                                                        score = row.totalScore,
                                                        isLeader = maxTot != null && row.totalScore == maxTot && row.totalScore >= 55,
                                                        isLoading = false,
                                                        marketColors = marketColors,
                                                        modifier = Modifier.width(48.dp)
                                                    )
                                                    CompactTableColumn.FS -> {
                                                        if (selectedFsMetric == FsSubMetric.SCORE) {
                                                            PeerScoreBadgeCell(
                                                                score = row.fundamentalScore,
                                                                isLeader = maxFs != null && row.fundamentalScore == maxFs && row.fundamentalScore >= 55,
                                                                isLoading = false,
                                                                marketColors = marketColors,
                                                                modifier = Modifier.width(56.dp)
                                                            )
                                                        } else {
                                                            val v = resolveFsSubMetricValue(
                                                                metric = selectedFsMetric,
                                                                scores = peerScores,
                                                                fallbackFs = row.fundamentalScore,
                                                                fallbackRoe = row.roePct,
                                                                fallbackRoce = row.rocePct,
                                                                fallbackPe = row.peRatio,
                                                                fallbackProfitGrowth = row.yoyGrowthPct,
                                                                fallbackMarketCapCr = row.marketCapCr
                                                            )
                                                            val isSc = selectedFsMetric == FsSubMetric.VAL
                                                            val isSg = selectedFsMetric == FsSubMetric.SALES_GROWTH || selectedFsMetric == FsSubMetric.PROFIT_GROWTH
                                                            CompactValueCell(
                                                                text = formatFsSubMetric(selectedFsMetric, v),
                                                                color = colorForSubMetric(v, isSc, isSg, marketColors),
                                                                modifier = Modifier.width(56.dp)
                                                            )
                                                        }
                                                    }
                                                    CompactTableColumn.MS -> {
                                                        if (selectedMsMetric == MsSubMetric.SCORE) {
                                                            PeerScoreBadgeCell(
                                                                score = row.marginScore,
                                                                isLeader = maxMs != null && row.marginScore == maxMs && row.marginScore >= 55,
                                                                isLoading = isLoading,
                                                                marketColors = marketColors,
                                                                modifier = Modifier.width(56.dp)
                                                            )
                                                        } else {
                                                            val v = resolveMsSubMetricValue(
                                                                metric = selectedMsMetric,
                                                                scores = peerScores,
                                                                fallbackMs = row.marginScore,
                                                                fallbackMarginDelta = row.marginDeltaPct
                                                            )
                                                            val isSg = selectedMsMetric == MsSubMetric.MARGIN_DELTA || selectedMsMetric == MsSubMetric.OPM_VS_SECTOR
                                                            CompactValueCell(
                                                                text = formatMsSubMetric(selectedMsMetric, v),
                                                                color = colorForSubMetric(v, false, isSg, marketColors),
                                                                modifier = Modifier.width(56.dp)
                                                            )
                                                        }
                                                    }
                                                    CompactTableColumn.RS -> {
                                                        if (selectedRsMetric == RsSubMetric.SCORE) {
                                                            PeerScoreBadgeCell(
                                                                score = row.returnScore,
                                                                isLeader = maxRs != null && row.returnScore == maxRs && row.returnScore >= 55,
                                                                isLoading = false,
                                                                marketColors = marketColors,
                                                                modifier = Modifier.width(56.dp)
                                                            )
                                                        } else {
                                                            val v = resolveRsSubMetricValue(
                                                                metric = selectedRsMetric,
                                                                scores = peerScores,
                                                                fallbackRs = row.returnScore
                                                            )
                                                            CompactValueCell(
                                                                text = formatRsSubMetric(selectedRsMetric, v),
                                                                color = colorForSubMetric(v, false, true, marketColors),
                                                                modifier = Modifier.width(56.dp)
                                                            )
                                                        }
                                                    }
                                                    CompactTableColumn.SS -> {
                                                        if (selectedSsMetric == SsSubMetric.SCORE) {
                                                            PeerScoreBadgeCell(
                                                                score = row.shareholdingScore,
                                                                isLeader = maxSs != null && row.shareholdingScore == maxSs && row.shareholdingScore >= 55,
                                                                isLoading = isLoading,
                                                                marketColors = marketColors,
                                                                modifier = Modifier.width(56.dp)
                                                            )
                                                        } else {
                                                            val v = resolveSsSubMetricValue(
                                                                metric = selectedSsMetric,
                                                                scores = peerScores,
                                                                fallbackSs = row.shareholdingScore,
                                                                fallbackFPct = row.fPercent
                                                            )
                                                            val isSg = selectedSsMetric == SsSubMetric.QOQ_CHANGE
                                                            CompactValueCell(
                                                                text = formatSsSubMetric(selectedSsMetric, v),
                                                                color = colorForSubMetric(v, false, isSg, marketColors),
                                                                modifier = Modifier.width(56.dp)
                                                            )
                                                        }
                                                    }
                                                    CompactTableColumn.AR -> {
                                                        val normArPeer = row.symbol.trim().uppercase(Locale.US)
                                                        val livePeerLtp = com.example.data.repository.QuoteHub
                                                            .resolveLiveSnapshot(liveQuotes, row.symbol)?.ltp
                                                            ?.takeIf { it.isFinite() && it > 0.0 }
                                                        AnalystRatingBadgeCell(
                                                            ticker = row.ticker,
                                                            snapshot = com.example.data.repository.AnalystRatingHub
                                                                .resolve(analystRatings, row.symbol),
                                                            livePrice = livePeerLtp,
                                                            isRefreshing = normArPeer in refreshingArSymbols,
                                                            onRefreshRequested = {
                                                                peerScope.launch(Dispatchers.IO) {
                                                                    runCatching {
                                                                        com.example.GrowApplication.from(context)?.enrichmentRepository
                                                                            ?.fetchLiveAnalystRating(row.symbol, forceRefresh = true)
                                                                    }
                                                                }
                                                            },
                                                            modifier = Modifier.width(54.dp)
                                                        )
                                                    }
                                                    CompactTableColumn.LEADERSHIP -> {
                                                        val normSymPeer = row.symbol.trim().uppercase(Locale.US)
                                                        val cachedTags = com.example.domain.indicator.StockAttributeEngine
                                                            .resolveCachedTags(normSymPeer).orEmpty()
                                                        val leadLabel = com.example.domain.indicator.StockAttributeEngine
                                                            .resolveLeadershipLabel(row.symbol, sector)
                                                        val leadershipTagNames = setOf(
                                                            "sector leader", "industry leader",
                                                            "sector top 3", "industry top 3",
                                                            "sector momentum leader", "industry momentum leader"
                                                        )
                                                        val displayBadges = buildList {
                                                            if (leadLabel != "N/A") add(leadLabel)
                                                            (cachedTags + row.tags).forEach { tag ->
                                                                val cleanTag = tag.trim()
                                                                if (cleanTag.isNotEmpty() &&
                                                                    cleanTag.lowercase(Locale.US) !in leadershipTagNames
                                                                ) {
                                                                    add(cleanTag)
                                                                }
                                                            }
                                                        }.distinctBy { it.lowercase(Locale.US) }
                                                            .ifEmpty {
                                                                (cachedTags + row.tags)
                                                                    .map { it.trim() }
                                                                    .filter { it.isNotEmpty() }
                                                                    .distinctBy { it.lowercase(Locale.US) }
                                                            }
                                                            .take(2)
                                                        Box(
                                                            contentAlignment = Alignment.CenterEnd,
                                                            modifier = Modifier
                                                                .width(124.dp)
                                                                .padding(horizontal = 2.dp)
                                                                .testTag("peer_ssa_cell_${row.symbol}")
                                                        ) {
                                                            if (displayBadges.isEmpty()) {
                                                                Text(
                                                                    text = "—",
                                                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                                                                    color = marketColors.subtleText,
                                                                    maxLines = 1,
                                                                    softWrap = false
                                                                )
                                                            } else {
                                                                androidx.compose.foundation.layout.FlowRow(
                                                                    horizontalArrangement = Arrangement.spacedBy(2.dp, Alignment.End),
                                                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                                                ) {
                                                                    displayBadges.take(2).forEach { badge ->
                                                                        val isGold = badge.contains("#1") || badge == "Sector Leader" || badge == "Industry Leader"
                                                                        val fg = if (isGold) {
                                                                            if (isDarkTheme) Color(0xFFFBBF24) else Color(0xFFB45309)
                                                                        } else {
                                                                            marketColors.gain
                                                                        }
                                                                        Surface(
                                                                            shape = RoundedCornerShape(4.dp),
                                                                            color = fg.copy(alpha = 0.14f)
                                                                        ) {
                                                                            Text(
                                                                                text = badge,
                                                                                style = MaterialTheme.typography.labelSmall.copy(
                                                                                    fontSize = 8.5.sp,
                                                                                    lineHeight = 10.sp,
                                                                                    fontWeight = FontWeight.Bold
                                                                                ),
                                                                                color = fg,
                                                                                maxLines = 1,
                                                                                softWrap = false,
                                                                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.5.dp)
                                                                            )
                                                                        }
                                                                    }
                                                                }
                                                            }
                                                        }
                                                    }
                                                    else -> Unit
                                                }
                                            }
                                            Spacer(modifier = Modifier.width(48.dp))
                                        }
                                    }
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(4.dp))
                        val sortDirText = if (sortPeerAsc) "low → high" else "high → low"
                        val sortColLabel = when (sortPeerCol) {
                            CompactTableSortCol.TS -> "TS (${selectedTsTimeframe.compactTableLabel()})"
                            CompactTableSortCol.VG -> "MVG (${selectedVgTimeframe.dropdownLabel})"
                            CompactTableSortCol.FS -> selectedFsMetric.menuLabel
                            CompactTableSortCol.MS -> selectedMsMetric.menuLabel
                            CompactTableSortCol.RS -> selectedRsMetric.menuLabel
                            CompactTableSortCol.SS -> selectedSsMetric.menuLabel
                            CompactTableSortCol.TOTAL -> "OSS"
                            else -> sortPeerCol.label
                        }
                        Text(
                            text = "Sorted $sortDirText $sortColLabel • Swipe metrics • Tap a peer to view its chart",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                            color = marketColors.subtleText
                        )
                    }
                }
            }
        }
    }

    if (showColumnPicker) {
        CustomizeColumnsBottomSheet(
            tableKey = tableKey,
            applicableColumns = orderedPeerColumns,
            hiddenColumns = hiddenColumns,
            isCustomOrder = isCustomOrder,
            onToggleColumn = { col, visible, applyToAll ->
                TableColumnPreferences.setColumnVisible(context, col, visible, tableKey, applyToAll)
            },
            onSwapColumns = { col, target, applyToAll ->
                TableColumnPreferences.swapColumns(context, col, target, tableKey, applyToAll)
            },
            onReset = { applyToAll ->
                TableColumnPreferences.resetAll(context, tableKey, applyToAll)
            },
            onDismiss = { showColumnPicker = false },
            pinnedLabel = "Stock"
        )
    }
}

@Composable
private fun PeerHeaderCol(
    label: String,
    modifier: Modifier = Modifier,
    color: Color? = null
) {
    val marketColors = LocalMarketColors.current
    Text(
        text = label,
        style = MaterialTheme.typography.labelSmall.copy(
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold
        ),
        color = color ?: marketColors.subtleText,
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
            val (fg, bg, bd) = when {
                score >= 75 -> Triple(marketColors.strongGain, marketColors.gain.copy(alpha = 0.24f), marketColors.gain.copy(alpha = 0.55f))
                score >= 60 -> Triple(marketColors.gain, marketColors.gain.copy(alpha = 0.14f), marketColors.gain.copy(alpha = 0.35f))
                score >= 45 -> Triple(marketColors.signalAmber, marketColors.signalAmber.copy(alpha = 0.17f), marketColors.signalAmber.copy(alpha = 0.40f))
                else -> Triple(marketColors.loss, marketColors.loss.copy(alpha = 0.18f), marketColors.loss.copy(alpha = 0.45f))
            }
            Surface(
                shape = RoundedCornerShape(6.dp),
                color = bg,
                border = BorderStroke(if (isLeader) 1.1.dp else 0.55.dp, if (isLeader) fg else bd)
            ) {
                Text(
                    text = score.toString(),
                    style = TabularPriceStyle.copy(
                        fontSize = 12.sp,
                        fontWeight = if (isLeader || score >= 75) FontWeight.ExtraBold else FontWeight.Bold,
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
