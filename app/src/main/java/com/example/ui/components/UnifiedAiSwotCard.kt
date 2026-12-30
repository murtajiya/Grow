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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.model.SwotUiState
import com.example.ui.theme.LocalMarketColors
import com.example.ui.viewmodel.AiFundamentalUiState

/**
 * Consolidated single-action AI & SWOT Analysis card featuring:
 * - One unified `Analyze` / `Refresh` button (0 background AI calls)
 * - Compact `+S / -W / +O / -T` Trendlyne summary boxes always visible inside the card
 * - Sleek `Summary` | `SWOT` tab switcher backed by existing Room/AiStockCacheStore caches
 */
@Composable
fun UnifiedAiSwotCard(
    ticker: String,
    aiState: AiFundamentalUiState,
    swotState: SwotUiState,
    onAnalyzeAll: (forceRefresh: Boolean) -> Unit,
    initiallyExpanded: Boolean = true,
    modifier: Modifier = Modifier
) {
    val marketColors = LocalMarketColors.current
    var expanded by rememberSaveable("unified_ai_swot_expanded_$ticker") {
        mutableStateOf(initiallyExpanded)
    }
    var selectedTab by rememberSaveable("unified_ai_swot_tab_$ticker") {
        mutableIntStateOf(0) // 0 = Summary, 1 = SWOT
    }

    val activeSwot = when (swotState) {
        is SwotUiState.Success -> swotState.analysis
        is SwotUiState.Loading -> swotState.cachedAnalysis
        is SwotUiState.Error -> swotState.cachedAnalysis
        SwotUiState.Idle -> null
    }
    val isSwotFromCache = when (swotState) {
        is SwotUiState.Success -> swotState.isFromCache
        else -> activeSwot != null
    }
    val isAiLoading = aiState is AiFundamentalUiState.Loading
    val isSwotLoading = swotState is SwotUiState.Loading
    val isAnyLoading = isAiLoading || isSwotLoading
    val hasAnyResult = (aiState is AiFundamentalUiState.Success) || (activeSwot != null)

    val subtitleText = when {
        isAnyLoading -> "Analyzing scores, ratios, news & catalysts..."
        activeSwot != null -> {
            val total = activeSwot.strengths.size + activeSwot.weaknesses.size +
                activeSwot.opportunities.size + activeSwot.threats.size
            "S:${activeSwot.strengths.size} • W:${activeSwot.weaknesses.size} • O:${activeSwot.opportunities.size} • T:${activeSwot.threats.size} ($total findings)"
        }
        aiState is AiFundamentalUiState.Success ->
            aiState.analysis.overallVerdict.ifBlank { "AI & SWOT analysis ready" }
        aiState is AiFundamentalUiState.Error -> aiState.message
        swotState is SwotUiState.Error -> swotState.message
        else -> "Unified Gemini summary & SWOT from verified <=14d data"
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        border = BorderStroke(1.dp, marketColors.cardBorder),
        modifier = modifier
            .fillMaxWidth()
            .testTag("unified_ai_swot_card")
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp)) {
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
                        .testTag("unified_ai_swot_expand_toggle"),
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
                                text = "AI & SWOT Analysis",
                                style = MaterialTheme.typography.titleSmall.copy(
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.Bold
                                ),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            activeSwot?.let { SwotStanceBadge(stance = it.overallStance) }
                        }
                        if (!expanded) {
                            Text(
                                text = subtitleText,
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                color = if ((aiState is AiFundamentalUiState.Error || swotState is SwotUiState.Error) && !hasAnyResult) {
                                    marketColors.loss
                                } else {
                                    marketColors.subtleText
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Icon(
                        imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = if (expanded) "Collapse AI and SWOT Analysis" else "Expand AI and SWOT Analysis",
                        tint = marketColors.subtleText,
                        modifier = Modifier.size(20.dp)
                    )
                }

                Spacer(modifier = Modifier.width(6.dp))

                FilledTonalButton(
                    onClick = {
                        expanded = true
                        onAnalyzeAll(hasAnyResult)
                    },
                    enabled = !isAnyLoading,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                    modifier = Modifier
                        .height(32.dp)
                        .testTag("unified_ai_swot_analyze_button")
                ) {
                    if (isAnyLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(12.dp),
                            strokeWidth = 2.dp
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = "Analyzing...",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            maxLines = 1
                        )
                    } else {
                        Icon(
                            imageVector = if (hasAnyResult) Icons.Rounded.Refresh else Icons.Rounded.AutoAwesome,
                            contentDescription = if (hasAnyResult) "Refresh AI & SWOT" else "Analyze AI & SWOT",
                            modifier = Modifier.size(13.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = if (hasAnyResult) "Refresh" else "Analyze",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            maxLines = 1
                        )
                    }
                }
            }

            if (isAnyLoading) {
                Spacer(modifier = Modifier.height(6.dp))
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            AnimatedVisibility(
                visible = expanded,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // Always-visible compact +S / -W / +O / -T summary pills
                    SwotTrendlyneNumberBoxes(
                        strengthsCount = activeSwot?.strengths?.size,
                        weaknessesCount = activeSwot?.weaknesses?.size,
                        opportunitiesCount = activeSwot?.opportunities?.size,
                        threatsCount = activeSwot?.threats?.size,
                        tagPrefix = "unified_swot",
                        onBoxClick = {
                            if (!hasAnyResult && !isAnyLoading) {
                                onAnalyzeAll(false)
                            } else {
                                selectedTab = 1
                            }
                        }
                    )

                    // Sleek 2-tab switcher: Summary | SWOT
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        border = BorderStroke(0.75.dp, marketColors.cardBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("unified_ai_swot_tabs")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(2.dp),
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            listOf("Summary", "SWOT").forEachIndexed { idx, label ->
                                val active = selectedTab == idx
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(30.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(
                                            if (active) MaterialTheme.colorScheme.primary else Color.Transparent
                                        )
                                        .clickable(role = Role.Tab) { selectedTab = idx }
                                        .semantics { selected = active }
                                        .testTag("unified_ai_swot_tab_${label.lowercase()}")
                                ) {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = 11.5.sp,
                                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
                                        ),
                                        color = if (active) {
                                            MaterialTheme.colorScheme.onPrimary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }

                    if (selectedTab == 0) {
                        when (aiState) {
                            AiFundamentalUiState.Idle -> {
                                Surface(
                                    shape = RoundedCornerShape(9.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                                    border = BorderStroke(0.5.dp, marketColors.cardBorder),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "Tap Analyze for a unified Gemini synthesis of FS/MS/SS/MAS/TS/RS/TOT scores, P/E, ROCE, QoQ/YoY growth, News Sentiment Gauge, and latest <=14d verified filings for $ticker.",
                                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp, lineHeight = 16.sp),
                                        color = marketColors.subtleText,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                                    )
                                }
                            }
                            AiFundamentalUiState.Loading -> {
                                Text(
                                    text = "Synthesizing verified financials, scores & <=14d news catalysts...",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                                    color = marketColors.subtleText
                                )
                            }
                            is AiFundamentalUiState.Error -> {
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = marketColors.lossContainer,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("ai_fundamental_error")
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = aiState.message,
                                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                                            color = marketColors.loss,
                                            modifier = Modifier.weight(1f)
                                        )
                                        TextButton(onClick = { onAnalyzeAll(true) }) {
                                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(14.dp))
                                            Spacer(modifier = Modifier.width(3.dp))
                                            Text("Retry", style = MaterialTheme.typography.labelSmall)
                                        }
                                    }
                                }
                            }
                            is AiFundamentalUiState.Success -> {
                                AiFundamentalResultContent(analysis = aiState.analysis)
                            }
                        }
                    } else {
                        if (swotState is SwotUiState.Error) {
                            SwotErrorBanner(
                                message = swotState.message,
                                onRetry = { onAnalyzeAll(true) },
                                testTag = "swot_error_banner"
                            )
                        }
                        if (activeSwot != null) {
                            SwotAnalysisBody(
                                analysis = activeSwot,
                                isFromCache = isSwotFromCache,
                                tagPrefix = "unified_swot",
                                includeSummaryStrip = false
                            )
                        } else if (swotState is SwotUiState.Loading) {
                            Text(
                                text = swotState.statusMessage,
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                                color = marketColors.subtleText
                            )
                        } else {
                            Surface(
                                shape = RoundedCornerShape(9.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                                border = BorderStroke(0.5.dp, marketColors.cardBorder),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "Tap Analyze to generate the full Strengths, Weaknesses, Opportunities, and Threats matrix grounded in verified <=14d catalysts for $ticker.",
                                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp, lineHeight = 16.sp),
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
}
