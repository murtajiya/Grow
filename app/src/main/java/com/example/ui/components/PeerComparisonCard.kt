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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.ArrowDropUp
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CompareArrows
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Settings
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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

    var expanded by rememberSaveable("peer_comparison_expanded_$symbol") {
        mutableStateOf(initiallyExpanded)
    }
    val competitorCount = peers.count { !it.isCurrentStock }
    val cleanSector = sector?.trim()?.takeIf { it.isNotBlank() && !it.equals("Unknown", ignoreCase = true) }

    val atomicSnapshot by com.example.data.repository.AtomicMarketSnapshotHub.snapshot.collectAsStateWithLifecycle()
    val unifiedScores = atomicSnapshot.unifiedScores
    val uvgMap = atomicSnapshot.unifiedVgResults
    val store = remember(context) { com.example.data.local.FastLocalStateStore(context.applicationContext) }
    androidx.compose.runtime.LaunchedEffect(store) {
        com.example.data.repository.UnifiedVolumeGainerEngine.attachPreferencesStore(store)
    }
    val selectedVgTimeframe by com.example.data.repository.UnifiedVolumeGainerEngine.globalTimeframe
        .collectAsStateWithLifecycle()
    var showVgTimeframeMenu by remember { mutableStateOf(false) }
    var sortPeersByVg by rememberSaveable("peer_sort_by_vg_$symbol") { mutableStateOf(false) }
    var sortPeersVgAsc by rememberSaveable("peer_sort_vg_asc_$symbol") { mutableStateOf(false) }
    val horizontalScrollState = rememberScrollState()
    val isDarkTheme = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val gearAccent = if (isDarkTheme) Color(0xFF2DD4BF) else Color(0xFF0F766E)
    val gearActive = hiddenColumns.any { it.peerAllowed } || isCustomOrder

    val resolvedPeers = remember(peers, unifiedScores, uvgMap, sortPeersByVg, sortPeersVgAsc, selectedVgTimeframe) {
        val mapped = if (unifiedScores.isEmpty()) peers
        else peers.map { row ->
            val u = com.example.domain.indicator.UnifiedScoreEngine.resolve(unifiedScores, row.symbol)
            if (u == null) row
            else row.copy(
                technicalScore = u.tsScore,
                fundamentalScore = u.fsScore,
                returnScore = u.rsScore ?: row.returnScore,
                shareholdingScore = u.ssScore ?: row.shareholdingScore,
                marginScore = u.msScore ?: row.marginScore,
                masScore = u.masScore ?: row.masScore,
                fPercent = u.ssSummary.pdfQoqPct?.takeIf { it.isFinite() } ?: row.fPercent,
                totalScore = u.totalScore ?: row.totalScore
            )
        }
        val deduped = mapped.distinctBy { it.symbol }
        if (sortPeersByVg) {
            deduped.sortedWith(
                compareBy<PeerComparisonRow> {
                    com.example.data.repository.UnifiedVolumeGainerEngine
                        .resolve(uvgMap, it.symbol)?.scoreFor(selectedVgTimeframe) == null
                }.thenComparing(
                    if (sortPeersVgAsc) compareBy {
                        com.example.data.repository.UnifiedVolumeGainerEngine
                            .resolve(uvgMap, it.symbol)?.scoreFor(selectedVgTimeframe) ?: 0
                    } else compareByDescending {
                        com.example.data.repository.UnifiedVolumeGainerEngine
                            .resolve(uvgMap, it.symbol)?.scoreFor(selectedVgTimeframe) ?: 0
                    }
                )
            )
        } else {
            deduped
        }
    }
    val maxTs = resolvedPeers.maxOfOrNull { it.technicalScore }
    val maxFs = resolvedPeers.maxOfOrNull { it.fundamentalScore }
    val maxRs = resolvedPeers.mapNotNull { it.returnScore }.maxOrNull()
    val maxF = resolvedPeers.mapNotNull { it.fPercent }.maxOrNull()
    val maxSs = resolvedPeers.mapNotNull { it.shareholdingScore }.maxOrNull()
    val maxMs = resolvedPeers.mapNotNull { it.marginScore }.maxOrNull()
    val maxMas = resolvedPeers.mapNotNull { it.masScore }.maxOrNull()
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
                    if (expanded && resolvedPeers.isNotEmpty()) {
                        IconButton(
                            onClick = { showColumnPicker = true },
                            modifier = Modifier.testTag("peer_columns_settings_button")
                        ) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = gearAccent.copy(alpha = if (gearActive) 0.22f else 0.13f),
                                border = BorderStroke(0.7.dp, gearAccent.copy(alpha = if (gearActive) 0.65f else 0.35f)),
                                modifier = Modifier.size(24.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.Settings,
                                        contentDescription = "Customize peer columns",
                                        tint = gearAccent,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            }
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
                                            .width(140.dp)
                                            .padding(start = 8.dp, end = 6.dp)
                                    )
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
                                                CompactTableColumn.TOTAL -> PeerHeaderCol("OSS", Modifier.width(52.dp), colTint)
                                                CompactTableColumn.TS -> PeerHeaderCol("TS", Modifier.width(48.dp), colTint)
                                                CompactTableColumn.MAS -> PeerHeaderCol("MAS", Modifier.width(50.dp), colTint)
                                                CompactTableColumn.FS -> PeerHeaderCol("FS", Modifier.width(48.dp), colTint)
                                                CompactTableColumn.MS -> PeerHeaderCol("MS", Modifier.width(48.dp), colTint)
                                                CompactTableColumn.RS -> PeerHeaderCol("RS", Modifier.width(48.dp), colTint)
                                                CompactTableColumn.SS -> PeerHeaderCol("SS", Modifier.width(48.dp), colTint)
                                                CompactTableColumn.F_PCT -> PeerHeaderCol("F%", Modifier.width(64.dp), colTint)
                                                CompactTableColumn.LEADERSHIP -> PeerHeaderCol("Leadership", Modifier.width(80.dp), colTint)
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
                                                                text = "VG(${selectedVgTimeframe.dropdownLabel})",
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
                                                                contentDescription = "Select VG timeframe",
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
                                                                        text = "Sort by VG (${selectedVgTimeframe.dropdownLabel}) ${if (sortPeersByVg && sortPeersVgAsc) "↑" else "↓"}",
                                                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                                                        color = if (sortPeersByVg) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                                                    )
                                                                },
                                                                trailingIcon = {
                                                                    Icon(
                                                                        imageVector = if (sortPeersByVg && sortPeersVgAsc) Icons.Rounded.ArrowDropUp else Icons.Rounded.ArrowDropDown,
                                                                        contentDescription = null,
                                                                        tint = if (sortPeersByVg) MaterialTheme.colorScheme.primary else marketColors.subtleText
                                                                    )
                                                                },
                                                                onClick = {
                                                                    if (sortPeersByVg) {
                                                                        sortPeersVgAsc = !sortPeersVgAsc
                                                                    } else {
                                                                        sortPeersByVg = true
                                                                        sortPeersVgAsc = false
                                                                    }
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
                                                                            text = "VG (${tf.dropdownLabel})",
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
                                                                        store.saveTableVgTimeframe(tableKey, tf.name)
                                                                        sortPeersByVg = true
                                                                        sortPeersVgAsc = false
                                                                        showVgTimeframeMenu = false
                                                                    },
                                                                    modifier = Modifier.testTag("peer_vg_tf_${tf.dropdownLabel.lowercase(Locale.US)}")
                                                                )
                                                            }
                                                        }
                                                    }
                                                }
                                                else -> Unit
                                            }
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
                                        // Pinned Stock column + compact inline horizontal "Current" pill
                                        Column(
                                            modifier = Modifier
                                                .width(140.dp)
                                                .padding(start = 8.dp, end = 6.dp, top = 5.dp, bottom = 5.dp)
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
                                            if (row.tags.isNotEmpty()) {
                                                FlowRow(
                                                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(top = 2.dp)
                                                ) {
                                                    row.tags.take(2).forEach { tag ->
                                                        val (tagFg, tagBg) = peerTagColors(tag, marketColors)
                                                        Surface(
                                                            shape = RoundedCornerShape(4.dp),
                                                            color = tagBg
                                                        ) {
                                                            Text(
                                                                text = tag,
                                                                style = MaterialTheme.typography.labelSmall.copy(
                                                                    fontSize = 9.sp,
                                                                    fontWeight = FontWeight.Bold,
                                                                    lineHeight = 10.5.sp
                                                                ),
                                                                color = tagFg,
                                                                maxLines = 1,
                                                                softWrap = false,
                                                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                                            )
                                                        }
                                                    }
                                                }
                                            } else {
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
                                            visiblePeerColumns.forEach { col ->
                                                when (col) {
                                                    CompactTableColumn.TOTAL -> PeerScoreBadgeCell(
                                                        score = row.totalScore,
                                                        isLeader = maxTot != null && row.totalScore == maxTot && row.totalScore >= 55,
                                                        isLoading = false,
                                                        marketColors = marketColors,
                                                        modifier = Modifier.width(52.dp)
                                                    )
                                                    CompactTableColumn.TS -> PeerScoreBadgeCell(
                                                        score = row.technicalScore,
                                                        isLeader = maxTs != null && row.technicalScore == maxTs && row.technicalScore >= 55,
                                                        isLoading = false,
                                                        marketColors = marketColors,
                                                        modifier = Modifier.width(48.dp)
                                                    )
                                                    CompactTableColumn.MAS -> PeerScoreBadgeCell(
                                                        score = row.masScore,
                                                        isLeader = maxMas != null && row.masScore == maxMas && row.masScore >= 55,
                                                        isLoading = false,
                                                        marketColors = marketColors,
                                                        modifier = Modifier.width(50.dp)
                                                    )
                                                    CompactTableColumn.FS -> PeerScoreBadgeCell(
                                                        score = row.fundamentalScore,
                                                        isLeader = maxFs != null && row.fundamentalScore == maxFs && row.fundamentalScore >= 55,
                                                        isLoading = false,
                                                        marketColors = marketColors,
                                                        modifier = Modifier.width(48.dp)
                                                    )
                                                    CompactTableColumn.MS -> PeerScoreBadgeCell(
                                                        score = row.marginScore,
                                                        isLeader = maxMs != null && row.marginScore == maxMs && row.marginScore >= 55,
                                                        isLoading = isLoading,
                                                        marketColors = marketColors,
                                                        modifier = Modifier.width(48.dp)
                                                    )
                                                    CompactTableColumn.RS -> PeerScoreBadgeCell(
                                                        score = row.returnScore,
                                                        isLeader = maxRs != null && row.returnScore == maxRs && row.returnScore >= 55,
                                                        isLoading = false,
                                                        marketColors = marketColors,
                                                        modifier = Modifier.width(48.dp)
                                                    )
                                                    CompactTableColumn.SS -> PeerScoreBadgeCell(
                                                        score = row.shareholdingScore,
                                                        isLeader = maxSs != null && row.shareholdingScore == maxSs && row.shareholdingScore >= 55,
                                                        isLoading = isLoading,
                                                        marketColors = marketColors,
                                                        modifier = Modifier.width(48.dp)
                                                    )
                                                    CompactTableColumn.F_PCT -> PeerFPercentBadgeCell(
                                                        fPercent = row.fPercent,
                                                        isLeader = maxF != null && row.fPercent != null && row.fPercent == maxF && row.fPercent > 0.0,
                                                        isLoading = isLoading,
                                                        marketColors = marketColors,
                                                        modifier = Modifier.width(64.dp)
                                                    )
                                                    CompactTableColumn.LEADERSHIP -> {
                                                        val leadLabel = com.example.domain.indicator.StockAttributeEngine
                                                            .resolveLeadershipLabel(row.symbol, sector)
                                                        Box(
                                                            contentAlignment = Alignment.CenterEnd,
                                                            modifier = Modifier.width(80.dp)
                                                        ) {
                                                            Text(
                                                                text = leadLabel,
                                                                style = MaterialTheme.typography.labelSmall.copy(
                                                                    fontSize = 9.5.sp,
                                                                    fontWeight = if (leadLabel != "N/A") FontWeight.Bold else FontWeight.Normal
                                                                ),
                                                                color = if (leadLabel.contains("#1")) {
                                                                    if (isDarkTheme) Color(0xFFFBBF24) else Color(0xFFB45309)
                                                                } else if (leadLabel != "N/A") {
                                                                    marketColors.gain
                                                                } else {
                                                                    marketColors.subtleText
                                                                },
                                                                maxLines = 1,
                                                                softWrap = false
                                                            )
                                                        }
                                                    }
                                                    CompactTableColumn.VG -> {
                                                        val sc = com.example.data.repository.UnifiedVolumeGainerEngine
                                                            .resolve(uvgMap, row.symbol)?.scoreFor(selectedVgTimeframe)
                                                        val (fg, bg) = vgMtfHeatmapColors(sc, marketColors, isDarkTheme)
                                                        Box(
                                                            contentAlignment = Alignment.CenterEnd,
                                                            modifier = Modifier
                                                                .width(64.dp)
                                                                .testTag("peer_vg_cell_${row.ticker.lowercase(Locale.US)}")
                                                        ) {
                                                            Surface(shape = RoundedCornerShape(4.dp), color = bg) {
                                                                Text(
                                                                    text = com.example.data.repository.UnifiedVolumeGainerEngine.formatScore(sc),
                                                                    style = TabularPriceStyle.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Bold),
                                                                    color = fg,
                                                                    maxLines = 1,
                                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                                )
                                                            }
                                                        }
                                                    }
                                                    else -> Unit
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(4.dp))
                        val sortCaption = if (sortPeersByVg) {
                            "Sorted ${if (sortPeersVgAsc) "low → high" else "high → low"} VG (${selectedVgTimeframe.dropdownLabel})"
                        } else {
                            "Sorted high → low Total Score (TOT)"
                        }
                        Text(
                            text = "$sortCaption • Swipe scores • Tap a peer to view its chart",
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

private fun peerTagColors(tag: String, marketColors: MarketColors): Pair<Color, Color> = when (tag) {
    "Sector Leader", "Top Growth", "SS Accumulation" ->
        marketColors.strongGain to marketColors.gain.copy(alpha = 0.18f)
    "PE Quality", "PB Quality", "ROE High", "ROCE High", "Margin↑", "Momentum↑" ->
        marketColors.gain to marketColors.gain.copy(alpha = 0.14f)
    else -> marketColors.signalAmber to marketColors.signalAmber.copy(alpha = 0.16f)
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
