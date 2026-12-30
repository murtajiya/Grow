package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.GppMaybe
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.domain.model.StockSwotAnalysis
import com.example.domain.model.SwotFinding
import com.example.domain.model.SwotUiState
import com.example.ui.theme.LocalMarketColors
import com.example.ui.theme.TabularPriceStyle
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Reusable SWOT Analysis UI card in Jetpack Compose displaying Strengths, Weaknesses,
 * Opportunities, and Threats in a balanced 2×2 four-grid matrix with domain icons,
 * explicit positive (`+`) / negative (`−`) visual markers, quantitative metric pills,
 * source attributions, and cache/refresh controls.
 */
@Composable
fun SWOTAnalysisCard(
    ticker: String,
    swotState: SwotUiState,
    onGenerate: () -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    title: String? = null,
    tagPrefix: String = "detail_swot",
    cardTestTag: String = "stock_swot_analysis_card",
    initiallyExpanded: Boolean = false
) {
    val marketColors = LocalMarketColors.current
    val isLoading = swotState is SwotUiState.Loading
    val activeAnalysis = when (swotState) {
        is SwotUiState.Success -> swotState.analysis
        is SwotUiState.Loading -> swotState.cachedAnalysis
        is SwotUiState.Error -> swotState.cachedAnalysis
        SwotUiState.Idle -> null
    }
    val hasResult = activeAnalysis != null
    val isFromCache = when (swotState) {
        is SwotUiState.Success -> swotState.isFromCache
        else -> activeAnalysis != null
    }
    var expanded by rememberSaveable("${cardTestTag}_expanded_$ticker") {
        mutableStateOf(initiallyExpanded)
    }

    val totalCount = activeAnalysis?.let {
        it.strengths.size + it.weaknesses.size + it.opportunities.size + it.threats.size
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        border = BorderStroke(1.dp, marketColors.cardBorder),
        modifier = modifier
            .fillMaxWidth()
            .testTag(cardTestTag)
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp)) {
            // Brief Header + Action Button + Dropdown Chevron
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { expanded = !expanded }
                        .padding(vertical = 2.dp)
                        .testTag("swot_expand_toggle"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = title ?: stringResource(R.string.swot_title),
                                style = MaterialTheme.typography.titleSmall.copy(
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.Bold
                                ),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            activeAnalysis?.let { swot ->
                                SwotStanceBadge(stance = swot.overallStance)
                            }
                        }
                        Text(
                            text = when {
                                activeAnalysis != null ->
                                    "S:${activeAnalysis.strengths.size} • W:${activeAnalysis.weaknesses.size} • O:${activeAnalysis.opportunities.size} • T:${activeAnalysis.threats.size} ($totalCount findings)"
                                swotState is SwotUiState.Loading -> swotState.statusMessage
                                swotState is SwotUiState.Error -> swotState.message
                                else -> "Strengths • Weaknesses • Opportunities • Threats"
                            },
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                            color = if (swotState is SwotUiState.Error && activeAnalysis == null) marketColors.loss else marketColors.subtleText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Icon(
                        imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = if (expanded) "Collapse SWOT details" else "Expand SWOT details",
                        tint = marketColors.subtleText,
                        modifier = Modifier.size(20.dp)
                    )
                }

                Spacer(modifier = Modifier.width(6.dp))

                FilledTonalButton(
                    onClick = {
                        expanded = true
                        if (hasResult) onRefresh() else onGenerate()
                    },
                    enabled = !isLoading,
                    contentPadding = PaddingValues(horizontal = 9.dp, vertical = 0.dp),
                    modifier = Modifier
                        .height(30.dp)
                        .testTag("swot_action_button")
                ) {
                    if (isLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(12.dp),
                            strokeWidth = 2.dp
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = "Analyzing...",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            maxLines = 1
                        )
                    } else {
                        Icon(
                            imageVector = if (hasResult) Icons.Rounded.Refresh else Icons.Rounded.AutoAwesome,
                            contentDescription = if (hasResult) {
                                stringResource(R.string.swot_refresh)
                            } else {
                                stringResource(R.string.swot_generate)
                            },
                            modifier = Modifier.size(13.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = if (hasResult) {
                                stringResource(R.string.swot_refresh)
                            } else {
                                stringResource(R.string.swot_generate)
                            },
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            maxLines = 1
                        )
                    }
                }
            }

            // Show compact loading progress immediately when actively generating
            if (swotState is SwotUiState.Loading) {
                Spacer(modifier = Modifier.height(6.dp))
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = swotState.statusMessage,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = marketColors.subtleText,
                    modifier = Modifier.testTag("swot_loading_indicator")
                )
            } else if (swotState is SwotUiState.Error && !expanded) {
                Spacer(modifier = Modifier.height(6.dp))
                SwotErrorBanner(
                    message = swotState.message,
                    onRetry = {
                        expanded = true
                        onRefresh()
                    },
                    testTag = "swot_error_banner"
                )
            }

            // Dropdown Expandable Detailed Summary Boxes + 2×2 Four-Grid Matrix + Sources
            AnimatedVisibility(
                visible = expanded,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                        .testTag("${tagPrefix}_expanded_body"),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SwotTrendlyneNumberBoxes(
                        strengthsCount = activeAnalysis?.strengths?.size,
                        weaknessesCount = activeAnalysis?.weaknesses?.size,
                        opportunitiesCount = activeAnalysis?.opportunities?.size,
                        threatsCount = activeAnalysis?.threats?.size,
                        tagPrefix = tagPrefix,
                        onBoxClick = {
                            if (swotState is SwotUiState.Idle) {
                                onGenerate()
                            }
                        }
                    )

                    if (swotState is SwotUiState.Error) {
                        SwotErrorBanner(
                            message = swotState.message,
                            onRetry = onRefresh,
                            testTag = "swot_error_banner"
                        )
                    }

                    if (activeAnalysis != null) {
                        SwotAnalysisBody(
                            analysis = activeAnalysis,
                            isFromCache = isFromCache,
                            tagPrefix = tagPrefix,
                            includeSummaryStrip = false
                        )
                    } else if (swotState is SwotUiState.Idle) {
                        Surface(
                            shape = RoundedCornerShape(9.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                            border = BorderStroke(0.5.dp, marketColors.cardBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "Tap ${stringResource(R.string.swot_generate)} to analyze verified financial statements, ratios, shareholding, corporate announcements & news for $ticker.",
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                                color = marketColors.subtleText,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Convenience alias used on StockDetailScreen (accessible from Screener, Watchlist, and Portfolio).
 */
@Composable
fun StockSwotAnalysisCard(
    ticker: String,
    swotState: SwotUiState,
    onGenerate: () -> Unit,
    onRefresh: () -> Unit,
    initiallyExpanded: Boolean = false,
    modifier: Modifier = Modifier
) {
    SWOTAnalysisCard(
        ticker = ticker,
        swotState = swotState,
        onGenerate = onGenerate,
        onRefresh = onRefresh,
        modifier = modifier,
        tagPrefix = "detail_swot",
        cardTestTag = "stock_swot_analysis_card",
        initiallyExpanded = initiallyExpanded
    )
}

/**
 * Compact expandable inline SWOT panel rendered inside PortfolioHoldingCard,
 * reusing the exact same 2×2 four-grid matrix.
 */
@Composable
fun PortfolioSwotPanel(
    ticker: String,
    swotState: SwotUiState,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier
) {
    val marketColors = LocalMarketColors.current
    val activeAnalysis = when (swotState) {
        is SwotUiState.Success -> swotState.analysis
        is SwotUiState.Loading -> swotState.cachedAnalysis
        is SwotUiState.Error -> swotState.cachedAnalysis
        SwotUiState.Idle -> null
    }
    val isFromCache = when (swotState) {
        is SwotUiState.Success -> swotState.isFromCache
        else -> activeAnalysis != null
    }

    Surface(
        shape = RoundedCornerShape(9.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)),
        modifier = modifier
            .fillMaxWidth()
            .testTag("portfolio_swot_panel_$ticker")
    ) {
        Column(
            modifier = Modifier.padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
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
                    Text(
                        text = "SWOT Matrix",
                        style = MaterialTheme.typography.labelMedium.copy(fontSize = 10.5.sp),
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    activeAnalysis?.let { swot ->
                        SwotStanceBadge(stance = swot.overallStance)
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    if (swotState !is SwotUiState.Loading) {
                        TextButton(
                            onClick = onRefresh,
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                            modifier = Modifier
                                .height(28.dp)
                                .testTag("portfolio_swot_refresh_$ticker")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Refresh $ticker SWOT analysis",
                                modifier = Modifier.size(13.dp)
                            )
                            Spacer(modifier = Modifier.width(3.dp))
                            Text(
                                text = "Refresh",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp)
                            )
                        }
                    }
                    Icon(
                        imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = if (expanded) "Collapse SWOT analysis" else "Expand SWOT analysis",
                        tint = marketColors.subtleText,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            if (swotState is SwotUiState.Loading) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Text(
                    text = swotState.statusMessage,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = marketColors.subtleText,
                    modifier = Modifier.testTag("portfolio_swot_loading_$ticker")
                )
            }

            if (swotState is SwotUiState.Error) {
                SwotErrorBanner(
                    message = swotState.message,
                    onRetry = onRefresh,
                    testTag = "portfolio_swot_error_$ticker"
                )
            }

            if (activeAnalysis != null) {
                if (!expanded) {
                    Text(
                        text = "S:${activeAnalysis.strengths.size} • W:${activeAnalysis.weaknesses.size} • O:${activeAnalysis.opportunities.size} • T:${activeAnalysis.threats.size}" +
                            if (activeAnalysis.executiveSummary.isNotBlank()) " — ${activeAnalysis.executiveSummary}" else "",
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                        color = marketColors.subtleText,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                AnimatedVisibility(
                    visible = expanded,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically()
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        SwotTrendlyneNumberBoxes(
                            strengthsCount = activeAnalysis.strengths.size,
                            weaknessesCount = activeAnalysis.weaknesses.size,
                            opportunitiesCount = activeAnalysis.opportunities.size,
                            threatsCount = activeAnalysis.threats.size,
                            tagPrefix = "portfolio_swot_$ticker",
                            onBoxClick = onToggleExpand
                        )
                        SwotAnalysisBody(
                            analysis = activeAnalysis,
                            isFromCache = isFromCache,
                            tagPrefix = "portfolio_swot_$ticker",
                            includeSummaryStrip = false
                        )
                    }
                }
            }
        }
    }
}

/**
 * Reusable 2×2 four-grid SWOT matrix displaying Strengths (top-left), Weaknesses (top-right),
 * Opportunities (bottom-left), and Threats (bottom-right) with equal-height rows and
 * distinct positive/negative indicator styling.
 */
@Composable
fun SwotFourGridMatrix(
    strengths: List<SwotFinding>,
    weaknesses: List<SwotFinding>,
    opportunities: List<SwotFinding>,
    threats: List<SwotFinding>,
    tagPrefix: String,
    modifier: Modifier = Modifier
) {
    val marketColors = LocalMarketColors.current

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("${tagPrefix}_four_grid"),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        // Row 1: Internal Factors — Strengths (+) | Weaknesses (−)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
                .testTag("${tagPrefix}_grid_row_top"),
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            SwotQuadrantCell(
                letter = "S",
                title = stringResource(R.string.swot_strengths),
                isPositive = true,
                icon = Icons.Rounded.CheckCircle,
                accentColor = marketColors.gain,
                containerColor = marketColors.gainContainer,
                findings = strengths,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .testTag("${tagPrefix}_strengths")
            )
            SwotQuadrantCell(
                letter = "W",
                title = stringResource(R.string.swot_weaknesses),
                isPositive = false,
                icon = Icons.Rounded.WarningAmber,
                accentColor = marketColors.signalAmber,
                containerColor = marketColors.signalAmberContainer,
                findings = weaknesses,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .testTag("${tagPrefix}_weaknesses")
            )
        }

        // Row 2: External Factors — Opportunities (+) | Threats (−)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
                .testTag("${tagPrefix}_grid_row_bottom"),
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            SwotQuadrantCell(
                letter = "O",
                title = stringResource(R.string.swot_opportunities),
                isPositive = true,
                icon = Icons.AutoMirrored.Rounded.TrendingUp,
                accentColor = marketColors.vwapCyan,
                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                findings = opportunities,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .testTag("${tagPrefix}_opportunities")
            )
            SwotQuadrantCell(
                letter = "T",
                title = stringResource(R.string.swot_threats),
                isPositive = false,
                icon = Icons.Rounded.GppMaybe,
                accentColor = marketColors.loss,
                containerColor = marketColors.lossContainer,
                findings = threats,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .testTag("${tagPrefix}_threats")
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SwotAnalysisBody(
    analysis: StockSwotAnalysis,
    isFromCache: Boolean,
    tagPrefix: String,
    includeSummaryStrip: Boolean = true
) {
    val marketColors = LocalMarketColors.current

    Column(
        verticalArrangement = Arrangement.spacedBy(7.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("${tagPrefix}_result")
    ) {
        if (includeSummaryStrip) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                SwotStanceBadge(stance = analysis.overallStance)
                Text(
                    text = "${analysis.ticker} • ${analysis.exchange}",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = marketColors.subtleText
                )
            }
            SwotCountSummaryStrip(
                strengthsCount = analysis.strengths.size,
                weaknessesCount = analysis.weaknesses.size,
                opportunitiesCount = analysis.opportunities.size,
                threatsCount = analysis.threats.size
            )
        }

        if (analysis.executiveSummary.isNotBlank()) {
            Text(
                text = analysis.executiveSummary,
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
                color = MaterialTheme.colorScheme.onSurface
            )
        }

        // Balanced 2×2 four-grid matrix
        SwotFourGridMatrix(
            strengths = analysis.strengths,
            weaknesses = analysis.weaknesses,
            opportunities = analysis.opportunities,
            threats = analysis.threats,
            tagPrefix = tagPrefix
        )

        // Explicit data unavailability / limitations notice
        analysis.dataLimitationsNote?.takeIf { it.isNotBlank() }?.let { note ->
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                border = BorderStroke(0.5.dp, marketColors.cardBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("${tagPrefix}_limitations")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Info,
                        contentDescription = "Data availability note",
                        tint = marketColors.subtleText,
                        modifier = Modifier
                            .padding(top = 1.dp)
                            .size(13.dp)
                    )
                    Text(
                        text = note,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = marketColors.subtleText
                    )
                }
            }
        }

        HorizontalDivider(color = marketColors.cardBorder.copy(alpha = 0.45f))

        // Source References + Date of Analysis footer
        Column(
            verticalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("${tagPrefix}_metadata")
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Analyzed ${formatSwotDate(analysis.analyzedAtMillis)}",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                    fontWeight = FontWeight.Medium,
                    color = marketColors.subtleText
                )
                Surface(
                    shape = RoundedCornerShape(4.dp),
                    color = if (isFromCache) MaterialTheme.colorScheme.surfaceVariant else marketColors.gainContainer
                ) {
                    Text(
                        text = if (isFromCache) "Cached" else "Fresh",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        color = if (isFromCache) marketColors.subtleText else marketColors.gain,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                    )
                }
            }

            if (analysis.sourceReferences.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    analysis.sourceReferences.forEach { source ->
                        Surface(
                            shape = RoundedCornerShape(4.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                        ) {
                            Text(
                                text = source,
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                color = marketColors.subtleText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Trendlyne-style 4 numbered SWOT summary boxes showing prominent count numbers
 * for Strengths (S), Weaknesses (W), Opportunities (O), and Threats (T).
 */
@Composable
internal fun SwotTrendlyneNumberBoxes(
    strengthsCount: Int?,
    weaknessesCount: Int?,
    opportunitiesCount: Int?,
    threatsCount: Int?,
    tagPrefix: String,
    onBoxClick: (() -> Unit)? = null
) {
    val marketColors = LocalMarketColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("${tagPrefix}_trendlyne_boxes"),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        SwotTrendlyneBox(
            letter = "S",
            label = "Strengths",
            count = strengthsCount,
            polarityGlyph = "+",
            accent = marketColors.gain,
            bg = marketColors.gainContainer,
            onClick = onBoxClick,
            modifier = Modifier
                .weight(1f)
                .testTag("${tagPrefix}_count_s")
        )
        SwotTrendlyneBox(
            letter = "W",
            label = "Weakness",
            count = weaknessesCount,
            polarityGlyph = "−",
            accent = marketColors.signalAmber,
            bg = marketColors.signalAmberContainer,
            onClick = onBoxClick,
            modifier = Modifier
                .weight(1f)
                .testTag("${tagPrefix}_count_w")
        )
        SwotTrendlyneBox(
            letter = "O",
            label = "Opps",
            count = opportunitiesCount,
            polarityGlyph = "+",
            accent = marketColors.vwapCyan,
            bg = MaterialTheme.colorScheme.secondaryContainer,
            onClick = onBoxClick,
            modifier = Modifier
                .weight(1f)
                .testTag("${tagPrefix}_count_o")
        )
        SwotTrendlyneBox(
            letter = "T",
            label = "Threats",
            count = threatsCount,
            polarityGlyph = "−",
            accent = marketColors.loss,
            bg = marketColors.lossContainer,
            onClick = onBoxClick,
            modifier = Modifier
                .weight(1f)
                .testTag("${tagPrefix}_count_t")
        )
    }
}

@Composable
private fun SwotTrendlyneBox(
    letter: String,
    label: String,
    count: Int?,
    polarityGlyph: String,
    accent: Color,
    bg: Color,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    val countText = count?.toString() ?: "—"
    Surface(
        shape = RoundedCornerShape(9.dp),
        color = bg.copy(alpha = 0.55f),
        border = BorderStroke(0.85.dp, accent.copy(alpha = 0.45f)),
        modifier = modifier
            .clip(RoundedCornerShape(9.dp))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .semantics {
                contentDescription = "$label $countText"
            }
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .background(accent.copy(alpha = 0.9f))
            )
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(1.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 5.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = polarityGlyph,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 9.sp,
                            fontWeight = FontWeight.ExtraBold
                        ),
                        color = accent
                    )
                    Text(
                        text = letter,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        color = accent
                    )
                }
                Text(
                    text = countText,
                    style = TabularPriceStyle.copy(
                        fontSize = 18.sp,
                        fontWeight = FontWeight.ExtraBold
                    ),
                    color = accent,
                    maxLines = 1
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 8.5.sp,
                        fontWeight = FontWeight.Medium
                    ),
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun SwotCountSummaryStrip(
    strengthsCount: Int,
    weaknessesCount: Int,
    opportunitiesCount: Int,
    threatsCount: Int
) {
    SwotTrendlyneNumberBoxes(
        strengthsCount = strengthsCount,
        weaknessesCount = weaknessesCount,
        opportunitiesCount = opportunitiesCount,
        threatsCount = threatsCount,
        tagPrefix = "summary_swot"
    )
}

/**
 * Single quadrant card inside the 2×2 four-grid SWOT layout with a top polarity bar,
 * semantic icon, explicit Positive (`+`) / Negative (`−`) visual marker, and structured findings.
 */
@Composable
private fun SwotQuadrantCell(
    letter: String,
    title: String,
    isPositive: Boolean,
    icon: ImageVector,
    accentColor: Color,
    containerColor: Color,
    findings: List<SwotFinding>,
    modifier: Modifier = Modifier
) {
    val marketColors = LocalMarketColors.current
    val polarityLabel = if (isPositive) "Positive" else "Negative"
    val polarityIcon = if (isPositive) Icons.Rounded.Add else Icons.Rounded.Remove
    val gradientBrush = Brush.verticalGradient(
        colors = listOf(
            containerColor.copy(alpha = 0.42f),
            containerColor.copy(alpha = 0.16f)
        )
    )

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = Color.Transparent,
        border = BorderStroke(0.85.dp, accentColor.copy(alpha = 0.42f)),
        modifier = modifier.semantics {
            contentDescription = "$title, $polarityLabel indicator, ${findings.size} findings"
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(gradientBrush)
        ) {
            // Top colored polarity indicator stripe
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .background(accentColor.copy(alpha = 0.85f))
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 7.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                // Header: Icon + Title + Positive/Negative visual marker pill
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = "$title ($polarityLabel)",
                            tint = accentColor,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = title,
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = accentColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Spacer(modifier = Modifier.width(3.dp))

                    // Explicit Positive (+) / Negative (−) visual marker with count
                    Surface(
                        shape = RoundedCornerShape(5.dp),
                        color = containerColor.copy(alpha = 0.95f),
                        border = BorderStroke(0.5.dp, accentColor.copy(alpha = 0.4f))
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.5.dp)
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(11.dp)
                                    .clip(CircleShape)
                                    .background(accentColor.copy(alpha = 0.18f))
                            ) {
                                Icon(
                                    imageVector = polarityIcon,
                                    contentDescription = polarityLabel,
                                    tint = accentColor,
                                    modifier = Modifier.size(9.dp)
                                )
                            }
                            Text(
                                text = "$letter${findings.size}",
                                style = TabularPriceStyle.copy(
                                    fontSize = 8.5.sp,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = accentColor,
                                maxLines = 1
                            )
                        }
                    }
                }

                if (findings.isEmpty()) {
                    Text(
                        text = "No verified $title data available.",
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontSize = 10.sp,
                            lineHeight = 13.sp
                        ),
                        color = marketColors.subtleText
                    )
                } else {
                    findings.forEachIndexed { idx, item ->
                        if (idx > 0) {
                            HorizontalDivider(color = accentColor.copy(alpha = 0.16f))
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = "${idx + 1}.",
                                    style = TabularPriceStyle.copy(
                                        fontSize = 10.sp,
                                        lineHeight = 13.5.sp,
                                        fontWeight = FontWeight.Bold
                                    ),
                                    color = accentColor
                                )
                                Text(
                                    text = item.title,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 10.5.sp,
                                        lineHeight = 13.5.sp,
                                        fontWeight = FontWeight.SemiBold
                                    ),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f)
                                )
                            }

                            item.metricTag?.takeIf { it.isNotBlank() }?.let { tag ->
                                Surface(
                                    shape = RoundedCornerShape(4.dp),
                                    color = containerColor.copy(alpha = 0.9f),
                                    modifier = Modifier.padding(start = 9.dp)
                                ) {
                                    Text(
                                        text = tag,
                                        style = TabularPriceStyle.copy(
                                            fontSize = 8.5.sp,
                                            fontWeight = FontWeight.Bold
                                        ),
                                        color = accentColor,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                    )
                                }
                            }

                            if (item.detail.isNotBlank() && !item.detail.equals(item.title, ignoreCase = true)) {
                                Text(
                                    text = item.detail,
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        fontSize = 9.8.sp,
                                        lineHeight = 13.sp
                                    ),
                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.86f),
                                    modifier = Modifier.padding(start = 9.dp)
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
internal fun SwotStanceBadge(stance: String) {
    val marketColors = LocalMarketColors.current
    val (color, bg) = when {
        stance.contains("Favorable", ignoreCase = true) ->
            marketColors.gain to marketColors.gainContainer
        stance.contains("High Risk", ignoreCase = true) ->
            marketColors.loss to marketColors.lossContainer
        else ->
            marketColors.signalAmber to marketColors.signalAmberContainer
    }
    Surface(shape = RoundedCornerShape(5.dp), color = bg) {
        Text(
            text = stance,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 9.5.sp,
                fontWeight = FontWeight.Bold
            ),
            color = color,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.5.dp)
        )
    }
}

@Composable
internal fun SwotErrorBanner(
    message: String,
    onRetry: () -> Unit,
    testTag: String
) {
    val marketColors = LocalMarketColors.current
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = marketColors.lossContainer,
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                color = marketColors.loss,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = onRetry) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = "Retry SWOT analysis",
                    modifier = Modifier.size(14.dp)
                )
                Spacer(modifier = Modifier.width(3.dp))
                Text(stringResource(R.string.retry), style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

internal fun formatSwotDate(epochMillis: Long): String {
    if (epochMillis <= 0L) return "Date unavailable"
    val sdf = SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.US).apply {
        timeZone = com.example.util.MarketHoursUtil.IST_TIME_ZONE
    }
    return sdf.format(Date(epochMillis))
}
