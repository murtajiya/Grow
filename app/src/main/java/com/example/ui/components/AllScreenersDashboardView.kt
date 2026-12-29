package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.ShowChart
import androidx.compose.material.icons.rounded.TrendingUp
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.repository.LiveQuoteSnapshot
import com.example.data.repository.QuoteHub
import com.example.domain.model.ConditionLogic
import com.example.domain.model.GrowwScreenerTab
import com.example.domain.model.IntradayStock
import com.example.notifications.ScreenerNewStockAlertTracker
import com.example.ui.theme.LocalMarketColors
import com.example.ui.theme.TabularPriceStyle
import com.example.ui.viewmodel.AllScreenerCardSummary

private const val MAX_PREVIEW_ROWS = 5

@Composable
fun AllScreenersDashboardView(
    summaries: List<AllScreenerCardSummary>,
    confluenceCounts: Map<String, Int>,
    onStockClick: (String) -> Unit,
    onToggleAlert: (AllScreenerCardSummary, Boolean) -> Unit,
    onEditScreener: (AllScreenerCardSummary) -> Unit,
    onAddSubScreener: (AllScreenerCardSummary) -> Unit,
    onExpandScreener: (AllScreenerCardSummary) -> Unit,
    modifier: Modifier = Modifier
) {
    val marketColors = LocalMarketColors.current
    val liveQuotes by QuoteHub.sharedLiveQuotes.collectAsStateWithLifecycle()

    val expandedState = remember { mutableStateMapOf<String, Boolean>() }
    val selectedSubGroupByScreener = remember { mutableStateMapOf<String, String?>() }

    if (summaries.isEmpty()) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .padding(24.dp)
                .testTag("all_screeners_empty_state"),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Layers,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(44.dp)
                )
                Text(
                    text = "No screeners loaded yet",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Your custom and built-in screeners will appear here once cached NSE quotes are ready.",
                    style = MaterialTheme.typography.bodySmall,
                    color = marketColors.subtleText,
                    textAlign = TextAlign.Center
                )
            }
        }
        return
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("all_screeners_dashboard_list"),
        contentPadding = PaddingValues(start = 10.dp, end = 10.dp, top = 4.dp, bottom = 18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        items(
            items = summaries,
            key = { it.id },
            contentType = { "all_screener_section_card" }
        ) { summary ->
            val isExpanded = expandedState[summary.id] ?: true
            val rawSelectedSubId = selectedSubGroupByScreener[summary.id]
            val selectedSubGroup = remember(rawSelectedSubId, summary.subGroups) {
                if (rawSelectedSubId == null) null
                else summary.subGroups.firstOrNull { it.groupId == rawSelectedSubId }
            }

            AllScreenerSectionCard(
                summary = summary,
                isExpanded = isExpanded,
                selectedSubGroupId = selectedSubGroup?.groupId,
                previewStocks = selectedSubGroup?.matchedStocks ?: summary.matchedStocks,
                confluenceCounts = confluenceCounts,
                liveQuotes = liveQuotes,
                onToggleCollapse = { expandedState[summary.id] = !isExpanded },
                onSelectSubGroup = { groupId ->
                    selectedSubGroupByScreener[summary.id] = groupId
                },
                onStockClick = onStockClick,
                onToggleAlert = { enabled -> onToggleAlert(summary, enabled) },
                onEdit = { onEditScreener(summary) },
                onAddSubScreener = { onAddSubScreener(summary) },
                onExpand = { onExpandScreener(summary) }
            )
        }
    }
}

@Composable
private fun AllScreenerSectionCard(
    summary: AllScreenerCardSummary,
    isExpanded: Boolean,
    selectedSubGroupId: String?,
    previewStocks: List<IntradayStock>,
    confluenceCounts: Map<String, Int>,
    liveQuotes: Map<String, LiveQuoteSnapshot>,
    onToggleCollapse: () -> Unit,
    onSelectSubGroup: (String?) -> Unit,
    onStockClick: (String) -> Unit,
    onToggleAlert: (Boolean) -> Unit,
    onEdit: () -> Unit,
    onAddSubScreener: () -> Unit,
    onExpand: () -> Unit
) {
    val marketColors = LocalMarketColors.current
    val visiblePreview = remember(previewStocks) {
        previewStocks.take(MAX_PREVIEW_ROWS)
    }

    val leadingIcon: ImageVector = when (summary.builtInTab) {
        GrowwScreenerTab.INTRADAY -> Icons.Rounded.Bolt
        GrowwScreenerTab.MOST_BOUGHT -> Icons.Rounded.TrendingUp
        GrowwScreenerTab.MTF_MOST_TRADED -> Icons.Rounded.ShowChart
        GrowwScreenerTab.VOLUME_SHOCKERS -> Icons.Rounded.LocalFireDepartment
        null -> Icons.Rounded.Bookmark
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, marketColors.cardBorder),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("all_screener_card_${summary.id}")
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Card Header — Collapse toggle + Name + Matched Count Badge
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggleCollapse)
                    .padding(start = 10.dp, end = 10.dp, top = 8.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = if (isExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = if (isExpanded) "Collapse ${summary.name}" else "Expand ${summary.name}",
                    tint = marketColors.subtleText,
                    modifier = Modifier.size(20.dp)
                )
                Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(15.dp)
                )
                Text(
                    text = summary.name,
                    style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp),
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (summary.subGroups.size > 1) {
                    Surface(
                        shape = RoundedCornerShape(5.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
                    ) {
                        Text(
                            text = if (summary.groupJoinMode == ConditionLogic.OR) "OR" else "AND",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                            fontWeight = FontWeight.Bold,
                            color = marketColors.subtleText,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                        )
                    }
                }
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = if (summary.totalCount > 0) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                    }
                ) {
                    Text(
                        text = "${summary.totalCount}/${summary.universeCount}",
                        style = TabularPriceStyle.copy(
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        color = if (summary.totalCount > 0) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            marketColors.subtleText
                        },
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                    )
                }
            }

            // Quick Action Bar (48.dp min touch targets preserved cleanly)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                QuickActionPill(
                    label = if (summary.isAlertEnabled) "Alert ON" else "Alert",
                    icon = if (summary.isAlertEnabled) {
                        Icons.Rounded.NotificationsActive
                    } else {
                        Icons.Rounded.NotificationsNone
                    },
                    highlighted = summary.isAlertEnabled,
                    contentDescription = if (summary.isAlertEnabled) {
                        "Disable alert for ${summary.name}"
                    } else {
                        "Enable alert for ${summary.name}"
                    },
                    onClick = { onToggleAlert(!summary.isAlertEnabled) },
                    testTag = "all_screener_alert_${summary.id}"
                )
                QuickActionPill(
                    label = "Edit",
                    icon = Icons.Rounded.Edit,
                    highlighted = false,
                    contentDescription = "Edit ${summary.name}",
                    onClick = onEdit,
                    testTag = "all_screener_edit_${summary.id}"
                )
                QuickActionPill(
                    label = "Sub-Screener",
                    icon = Icons.Rounded.Add,
                    highlighted = false,
                    contentDescription = "Add sub-screener to ${summary.name}",
                    onClick = onAddSubScreener,
                    testTag = "all_screener_add_sub_${summary.id}"
                )
                QuickActionPill(
                    label = "View All",
                    icon = Icons.Rounded.OpenInFull,
                    highlighted = false,
                    contentDescription = "Expand ${summary.name} full view",
                    onClick = onExpand,
                    testTag = "all_screener_expand_${summary.id}"
                )
            }

            AnimatedVisibility(
                visible = isExpanded,
                enter = expandVertically(),
                exit = shrinkVertically()
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    // Sub-screener filter chips
                    if (summary.subGroups.isNotEmpty()) {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 4.dp)
                        ) {
                            item(key = "all_chip") {
                                SubScreenerFilterChip(
                                    label = "All (${summary.totalCount})",
                                    selected = selectedSubGroupId == null,
                                    onClick = { onSelectSubGroup(null) },
                                    testTag = "all_screener_sub_all_${summary.id}"
                                )
                            }
                            itemsIndexed(summary.subGroups, key = { subIdx, g -> "${subIdx}_${g.groupId}" }) { _, subGroup ->
                                SubScreenerFilterChip(
                                    label = "${subGroup.title} (${subGroup.matchedStocks.size})",
                                    selected = selectedSubGroupId == subGroup.groupId,
                                    onClick = { onSelectSubGroup(subGroup.groupId) },
                                    testTag = "all_screener_sub_${summary.id}_${subGroup.groupId}"
                                )
                            }
                        }
                    }

                    HorizontalDivider(color = marketColors.cardBorder.copy(alpha = 0.7f))

                    if (visiblePreview.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 14.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "No stocks match right now",
                                style = MaterialTheme.typography.bodySmall,
                                color = marketColors.subtleText
                            )
                        }
                    } else {
                        // Compact Table Header
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f))
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Symbol",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                fontWeight = FontWeight.SemiBold,
                                color = marketColors.subtleText,
                                modifier = Modifier.weight(1.35f)
                            )
                            Text(
                                text = "1D%",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                fontWeight = FontWeight.SemiBold,
                                color = marketColors.subtleText,
                                textAlign = TextAlign.End,
                                modifier = Modifier.weight(0.75f)
                            )
                            Text(
                                text = "Vol %",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                fontWeight = FontWeight.SemiBold,
                                color = marketColors.subtleText,
                                textAlign = TextAlign.End,
                                modifier = Modifier.weight(0.78f)
                            )
                            Text(
                                text = "52W H",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                fontWeight = FontWeight.SemiBold,
                                color = marketColors.subtleText,
                                textAlign = TextAlign.End,
                                modifier = Modifier.weight(0.74f)
                            )
                            Text(
                                text = "52W L",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                fontWeight = FontWeight.SemiBold,
                                color = marketColors.subtleText,
                                textAlign = TextAlign.End,
                                modifier = Modifier.weight(0.74f)
                            )
                        }

                        visiblePreview.forEachIndexed { idx, stock ->
                            val live = QuoteHub.resolveLiveSnapshot(liveQuotes, stock.metadata.symbol)
                            val displayChangePct = live?.changePct ?: stock.changePercent
                            val displayLtp = live?.ltp ?: stock.lastPrice
                            val displayDown52H = if (stock.week52High > 0.0 && displayLtp > 0.0) {
                                ((stock.week52High - displayLtp) / stock.week52High) * 100.0
                            } else {
                                stock.downFrom52WHighPercent
                            }
                            val displayUp52L = if (stock.week52Low > 0.0 && displayLtp > 0.0) {
                                ((displayLtp - stock.week52Low) / stock.week52Low) * 100.0
                            } else {
                                stock.upFrom52WLowPercent
                            }
                            val confluence = confluenceCounts[
                                ScreenerNewStockAlertTracker.alertHistorySymbolKey(stock.metadata.symbol)
                            ] ?: 1
                            val matchedSubTags = summary.matchedGroupsBySymbol[stock.metadata.symbol].orEmpty()

                            PreviewStockRow(
                                stock = stock,
                                changePercent = displayChangePct,
                                volVsPrevPercent = stock.volumeVsWeekAvgPercent,
                                down52WHighPercent = displayDown52H,
                                up52WLowPercent = displayUp52L,
                                confluenceCount = confluence,
                                matchedSubTags = matchedSubTags,
                                onClick = { onStockClick(stock.metadata.symbol) },
                                testTag = "all_screener_preview_row_${summary.id}_${stock.metadata.symbol}"
                            )
                            if (idx < visiblePreview.lastIndex) {
                                HorizontalDivider(
                                    color = marketColors.cardBorder.copy(alpha = 0.45f),
                                    modifier = Modifier.padding(horizontal = 10.dp)
                                )
                            }
                        }

                        if (previewStocks.size > MAX_PREVIEW_ROWS) {
                            HorizontalDivider(color = marketColors.cardBorder.copy(alpha = 0.6f))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(onClick = onExpand)
                                    .padding(horizontal = 12.dp, vertical = 9.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "View all ${previewStocks.size} stocks",
                                    style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.5.sp),
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(14.dp)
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
private fun PreviewStockRow(
    stock: IntradayStock,
    changePercent: Double,
    volVsPrevPercent: Double,
    down52WHighPercent: Double,
    up52WLowPercent: Double,
    confluenceCount: Int,
    matchedSubTags: List<String>,
    onClick: () -> Unit,
    testTag: String
) {
    val marketColors = LocalMarketColors.current
    val chgColor = when {
        changePercent > 0.0 -> marketColors.gain
        changePercent < 0.0 -> marketColors.loss
        else -> marketColors.subtleText
    }
    val volColor = when {
        volVsPrevPercent > 50.0 -> marketColors.strongGain
        volVsPrevPercent > 0.0 -> marketColors.gain
        volVsPrevPercent < 0.0 -> marketColors.subtleText
        else -> marketColors.subtleText
    }
    val highDistColor = when {
        down52WHighPercent <= 5.0 -> marketColors.gain
        down52WHighPercent >= 25.0 -> marketColors.loss
        else -> MaterialTheme.colorScheme.onSurface
    }
    val lowDistColor = when {
        up52WLowPercent <= 5.0 -> marketColors.loss
        up52WLowPercent >= 30.0 -> marketColors.gain
        else -> MaterialTheme.colorScheme.onSurface
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1.35f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = stock.metadata.ticker,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (confluenceCount >= 2) {
                    Surface(
                        shape = RoundedCornerShape(4.dp),
                        color = marketColors.signalAmberContainer
                    ) {
                        Text(
                            text = "${confluenceCount}×",
                            style = TabularPriceStyle.copy(
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = marketColors.signalAmber,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                        )
                    }
                }
            }
            if (matchedSubTags.isNotEmpty()) {
                Text(
                    text = matchedSubTags.joinToString(" • "),
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                    color = marketColors.subtleText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Text(
            text = Formatters.formatSignedPercent(changePercent),
            style = TabularPriceStyle.copy(
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold
            ),
            color = chgColor,
            textAlign = TextAlign.End,
            maxLines = 1,
            modifier = Modifier.weight(0.75f)
        )
        Text(
            text = Formatters.formatSignedPercent(volVsPrevPercent),
            style = TabularPriceStyle.copy(
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium
            ),
            color = volColor,
            textAlign = TextAlign.End,
            maxLines = 1,
            modifier = Modifier.weight(0.78f)
        )
        Text(
            text = "-${String.format("%.1f", down52WHighPercent.coerceAtLeast(0.0))}%",
            style = TabularPriceStyle.copy(fontSize = 11.sp),
            color = highDistColor,
            textAlign = TextAlign.End,
            maxLines = 1,
            modifier = Modifier.weight(0.74f)
        )
        Text(
            text = "+${String.format("%.1f", up52WLowPercent.coerceAtLeast(0.0))}%",
            style = TabularPriceStyle.copy(fontSize = 11.sp),
            color = lowDistColor,
            textAlign = TextAlign.End,
            maxLines = 1,
            modifier = Modifier.weight(0.74f)
        )
    }
}

@Composable
private fun QuickActionPill(
    label: String,
    icon: ImageVector,
    highlighted: Boolean,
    contentDescription: String,
    onClick: () -> Unit,
    testTag: String
) {
    val marketColors = LocalMarketColors.current
    val bgColor: Color = if (highlighted) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.8f)
    } else {
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
    }
    val borderColor: Color = if (highlighted) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.7f)
    } else {
        marketColors.cardBorder
    }
    val contentColor: Color = if (highlighted) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(7.dp))
            .clickable(onClick = onClick)
            .testTag(testTag)
    ) {
        Surface(
            shape = RoundedCornerShape(7.dp),
            color = bgColor,
            border = BorderStroke(1.dp, borderColor)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = contentDescription,
                    tint = contentColor,
                    modifier = Modifier.size(13.dp)
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                    fontWeight = if (highlighted) FontWeight.Bold else FontWeight.Medium,
                    color = contentColor,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun SubScreenerFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    testTag: String
) {
    val marketColors = LocalMarketColors.current
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(999.dp))
            .clickable(onClick = onClick)
            .testTag(testTag)
    ) {
        Surface(
            shape = RoundedCornerShape(999.dp),
            color = if (selected) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
            },
            border = BorderStroke(
                1.dp,
                if (selected) MaterialTheme.colorScheme.primary else marketColors.cardBorder
            )
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) {
                    MaterialTheme.colorScheme.onPrimary
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                maxLines = 1,
                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
            )
        }
    }
}
