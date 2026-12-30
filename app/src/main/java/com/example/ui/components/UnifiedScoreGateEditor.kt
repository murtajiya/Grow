package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.domain.indicator.StockAttributeEngine
import com.example.domain.model.ConditionMatchMode
import com.example.domain.model.PriceMaComparisonOperator
import com.example.domain.model.ScreenerConditionConfig
import com.example.domain.model.UnifiedScoreGateRule
import com.example.domain.model.UnifiedScoreMetric
import com.example.domain.model.defaultUnifiedScoreGateRules
import com.example.ui.theme.LocalMarketColors
import java.util.Locale
import kotlin.math.abs

/**
 * Editable "Match Any N" Unified Scores Gate editor evaluating TOT, TS, FS, RS, SS, MS, MAS
 * strictly from cached [com.example.domain.indicator.UnifiedScoreEngine] scores plus optional
 * peer-relative attribute tags (0 extra network calls).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun UnifiedScoreGateSectionEditor(
    cfg: ScreenerConditionConfig,
    onUpdate: ((ScreenerConditionConfig) -> ScreenerConditionConfig) -> Unit
) {
    val marketColors = LocalMarketColors.current
    var searchQuery by remember { mutableStateOf("") }
    val normalizedQuery = searchQuery.trim().lowercase(Locale.US)

    val rules = remember(cfg.unifiedScoreGateRules) {
        val existing = cfg.unifiedScoreGateRules.distinctBy { it.metric }
        val byMetric = existing.associateBy { it.metric }
        val defaults = defaultUnifiedScoreGateRules()
        defaults.map { def -> byMetric[def.metric] ?: def }
    }
    val selectedTags = remember(cfg.unifiedScoreGateAttributeTags) {
        cfg.unifiedScoreGateAttributeTags
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinctBy { it.lowercase(Locale.US) }
    }
    val selectedTagsLower = remember(selectedTags) {
        selectedTags.mapTo(HashSet()) { it.lowercase(Locale.US) }
    }
    val filteredRules = remember(rules, normalizedQuery) {
        if (normalizedQuery.isEmpty()) rules
        else rules.filter { r ->
            r.metric.shortLabel.lowercase(Locale.US).contains(normalizedQuery) ||
                r.metric.label.lowercase(Locale.US).contains(normalizedQuery)
        }
    }
    val filteredTags = remember(normalizedQuery) {
        if (normalizedQuery.isEmpty()) StockAttributeEngine.ALL_ATTRIBUTE_TAGS
        else StockAttributeEngine.ALL_ATTRIBUTE_TAGS.filter { tag ->
            tag.lowercase(Locale.US).contains(normalizedQuery)
        }
    }

    val enabledScoreCount = rules.count { it.enabled }
    val enabledCount = enabledScoreCount + selectedTags.size
    val maxMatchOption = enabledCount.coerceAtLeast(1)
    val isAllMode = cfg.unifiedScoreGateMatchMode == ConditionMatchMode.ALL
    val effectiveN = when (cfg.unifiedScoreGateMatchMode) {
        ConditionMatchMode.ALL -> maxMatchOption
        ConditionMatchMode.ANY -> 1
        ConditionMatchMode.AT_LEAST_N -> cfg.unifiedScoreGateMinMatchCount.coerceIn(1, maxMatchOption)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("unified_score_gate_editor"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = "Evaluate cached UnifiedScoreEngine scores (TOT, TS, FS, RS, SS, MS, MAS) & peer-relative tags. Unavailable values are skipped cleanly.",
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
            color = marketColors.subtleText
        )

        // Compact searchable picker for scores & attribute tags
        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            singleLine = true,
            placeholder = {
                Text(
                    text = "Search scores (TOT, TS, FS…) or tags…",
                    style = MaterialTheme.typography.labelSmall
                )
            },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = "Search scores and tags",
                    tint = marketColors.subtleText,
                    modifier = Modifier.size(18.dp)
                )
            },
            trailingIcon = if (searchQuery.isNotEmpty()) {
                {
                    IconButton(onClick = { searchQuery = "" }) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Clear search",
                            tint = marketColors.subtleText,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            } else null,
            textStyle = MaterialTheme.typography.bodySmall,
            shape = RoundedCornerShape(9.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("usg_search_input")
        )

        // Dynamic Match Any N selector: 1..enabledCount, ALL
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Match Any:",
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            (1..maxMatchOption).forEach { n ->
                val selected = !isAllMode && effectiveN == n
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (selected) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                    },
                    border = BorderStroke(
                        1.dp,
                        if (selected) MaterialTheme.colorScheme.primary else marketColors.cardBorder
                    ),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .height(30.dp)
                        .clickable {
                            onUpdate { cur ->
                                cur.copy(
                                    unifiedScoreGateMatchMode = ConditionMatchMode.AT_LEAST_N,
                                    unifiedScoreGateMinMatchCount = n,
                                    unifiedScoreGateRules = rules
                                )
                            }
                        }
                        .testTag("usg_match_n_$n")
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.padding(horizontal = 10.dp)
                    ) {
                        Text(
                            text = n.toString(),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = if (isAllMode) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                },
                border = BorderStroke(
                    1.dp,
                    if (isAllMode) MaterialTheme.colorScheme.primary else marketColors.cardBorder
                ),
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .height(30.dp)
                    .clickable {
                        onUpdate { cur ->
                            cur.copy(
                                unifiedScoreGateMatchMode = ConditionMatchMode.ALL,
                                unifiedScoreGateMinMatchCount = maxMatchOption,
                                unifiedScoreGateRules = rules
                            )
                        }
                    }
                    .testTag("usg_match_all")
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.padding(horizontal = 10.dp)
                ) {
                    Text(
                        text = "ALL",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (isAllMode) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }

        val summaryText = when {
            enabledCount == 0 -> "No scores or tags enabled (gate is skipped)"
            isAllMode -> "Stock passes when ALL $enabledCount enabled condition(s) match"
            else -> "Any ${effectiveN.coerceIn(1, enabledCount)}/$enabledCount enabled score(s) & tag(s) must match"
        }
        Text(
            text = summaryText,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.primary
        )

        if (filteredRules.isNotEmpty()) {
            filteredRules.forEach { rule ->
                UnifiedScoreGateRuleRow(
                    rule = rule,
                    onUpdateRule = { nextRule ->
                        onUpdate { cur ->
                            val nextList = rules.map { r ->
                                if (r.metric == nextRule.metric) nextRule else r
                            }.distinctBy { it.metric }
                            cur.copy(unifiedScoreGateRules = nextList)
                        }
                    }
                )
            }
        }

        if (filteredTags.isNotEmpty()) {
            Text(
                text = "Peer-Relative Attribute Tags (${selectedTags.size} selected)",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Bold
                ),
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(top = 4.dp)
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("usg_attribute_tags_group")
            ) {
                filteredTags.forEach { tag ->
                    val tagLower = tag.lowercase(Locale.US)
                    val isSelected = tagLower in selectedTagsLower
                    FilterChip(
                        selected = isSelected,
                        onClick = {
                            onUpdate { cur ->
                                val current = cur.unifiedScoreGateAttributeTags
                                    .map { it.trim() }
                                    .filter { it.isNotEmpty() }
                                    .distinctBy { it.lowercase(Locale.US) }
                                val next = if (current.any { it.equals(tag, ignoreCase = true) }) {
                                    current.filterNot { it.equals(tag, ignoreCase = true) }
                                } else {
                                    (current + tag).distinctBy { it.lowercase(Locale.US) }
                                }
                                cur.copy(
                                    unifiedScoreGateRules = rules,
                                    unifiedScoreGateAttributeTags = next
                                )
                            }
                        },
                        label = {
                            Text(
                                text = tag,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 10.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                ),
                                maxLines = 1,
                                softWrap = false
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.primary
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = isSelected,
                            borderColor = marketColors.cardBorder,
                            selectedBorderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)
                        ),
                        modifier = Modifier
                            .heightIn(min = 32.dp)
                            .testTag("usg_tag_${tagLower.replace(" ", "_").replace("↑", "up")}")
                    )
                }
            }
        }
    }
}

@Composable
private fun UnifiedScoreGateRuleRow(
    rule: UnifiedScoreGateRule,
    onUpdateRule: (UnifiedScoreGateRule) -> Unit
) {
    val marketColors = LocalMarketColors.current
    val metricKey = rule.metric.name.lowercase(Locale.US)
    var textValue by remember(rule.id) {
        mutableStateOf(formatScoreThreshold(rule.threshold))
    }
    LaunchedEffect(rule.threshold) {
        val currentParsed = textValue.toDoubleOrNull()
        if (currentParsed == null || abs(currentParsed - rule.threshold) > 1e-6) {
            textValue = formatScoreThreshold(rule.threshold)
        }
    }

    Surface(
        shape = RoundedCornerShape(8.dp),
        color = if (rule.enabled) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)
        },
        border = BorderStroke(
            width = 1.dp,
            color = if (rule.enabled) MaterialTheme.colorScheme.primary.copy(alpha = 0.5f) else marketColors.cardBorder
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("usg_rule_row_$metricKey")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(7.dp),
                color = if (rule.enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .height(30.dp)
                    .width(50.dp)
                    .clickable { onUpdateRule(rule.copy(enabled = !rule.enabled)) }
                    .testTag("usg_rule_toggle_$metricKey")
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = rule.metric.shortLabel,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (rule.enabled) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Clip
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(7.dp),
                color = MaterialTheme.colorScheme.secondaryContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .height(30.dp)
                    .width(46.dp)
                    .clickable {
                        val nextOp = nextComparisonOperator(rule.operator)
                        onUpdateRule(rule.copy(operator = nextOp, enabled = true))
                    }
                    .testTag("usg_rule_op_$metricKey")
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = rule.operator.symbol,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            OutlinedTextField(
                value = textValue,
                onValueChange = { raw ->
                    val cleaned = raw.filter { it.isDigit() || it == '.' }
                    textValue = cleaned
                    cleaned.toDoubleOrNull()?.let { parsed ->
                        onUpdateRule(
                            rule.copy(
                                threshold = parsed.coerceIn(0.0, 100.0),
                                enabled = true
                            )
                        )
                    }
                },
                singleLine = true,
                placeholder = { Text("0–100", style = MaterialTheme.typography.labelSmall) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                textStyle = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier
                    .weight(1f)
                    .testTag("usg_rule_input_$metricKey")
            )
        }
    }
}

private fun nextComparisonOperator(current: PriceMaComparisonOperator): PriceMaComparisonOperator = when (current) {
    PriceMaComparisonOperator.GT -> PriceMaComparisonOperator.GTE
    PriceMaComparisonOperator.GTE -> PriceMaComparisonOperator.LT
    PriceMaComparisonOperator.LT -> PriceMaComparisonOperator.LTE
    PriceMaComparisonOperator.LTE -> PriceMaComparisonOperator.GT
}

private fun formatScoreThreshold(value: Double): String {
    val clamped = value.coerceIn(0.0, 100.0)
    return if (abs(clamped - clamped.toLong()) < 1e-6) {
        clamped.toLong().toString()
    } else {
        String.format(Locale.US, "%.1f", clamped)
    }
}

fun buildUnifiedScoreGateSubtitle(cfg: ScreenerConditionConfig): String {
    val activeScores = cfg.unifiedScoreGateRules.distinctBy { it.metric }.count { it.enabled }
    val activeTags = cfg.unifiedScoreGateAttributeTags
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .distinctBy { it.lowercase(Locale.US) }
        .size
    val active = activeScores + activeTags
    val tagSuffix = if (activeTags > 0) " • $activeTags tag${if (activeTags == 1) "" else "s"}" else ""
    if (active == 0) return "TOT, TS, FS, RS, SS, MS, MAS (0 active)"
    return when (cfg.unifiedScoreGateMatchMode) {
        ConditionMatchMode.ALL -> "ALL $active/$active • TOT/TS/FS/RS/SS/MS/MAS$tagSuffix"
        ConditionMatchMode.ANY -> "Any 1/$active • TOT/TS/FS/RS/SS/MS/MAS$tagSuffix"
        ConditionMatchMode.AT_LEAST_N -> {
            val req = cfg.unifiedScoreGateMinMatchCount.coerceIn(1, active)
            "Any $req/$active • TOT/TS/FS/RS/SS/MS/MAS$tagSuffix"
        }
    }
}

private val INLINE_SCORE_PRESETS = listOf(50, 60, 70, 80)

/**
 * Computes the average score for [metric] (or combined Total Score when [metric] is null)
 * across the currently cached in-memory [UnifiedScoreEngine.scores] snapshot (zero network calls).
 */
@Composable
private fun rememberCachedAverageScore(metric: UnifiedScoreMetric?): Int? {
    val scoresMap by com.example.domain.indicator.UnifiedScoreEngine.scores.collectAsStateWithLifecycle()
    return remember(scoresMap, metric) {
        if (scoresMap.isEmpty()) return@remember null
        var sum = 0.0
        var count = 0
        for (entry in scoresMap.values) {
            val value: Int? = when (metric) {
                UnifiedScoreMetric.TOT -> entry.totalScore
                UnifiedScoreMetric.TS -> entry.tsScore
                UnifiedScoreMetric.FS -> entry.fsScore
                UnifiedScoreMetric.RS -> entry.rsScore
                UnifiedScoreMetric.SS -> entry.ssScore
                UnifiedScoreMetric.MS -> entry.msScore
                UnifiedScoreMetric.MAS -> entry.masScore
                null -> entry.totalScore
            }
            if (value != null) {
                sum += value
                count++
            }
        }
        if (count == 0) null else kotlin.math.round(sum / count.toDouble()).toInt().coerceIn(0, 100)
    }
}

/**
 * Compact live Total Score badge shown in the Screener editor header alongside group/condition counts.
 */
@Composable
fun EditorTotalScoreBadge(modifier: Modifier = Modifier) {
    val marketColors = LocalMarketColors.current
    val avgTotal = rememberCachedAverageScore(metric = null)
    val label = avgTotal?.let { "Total $it" } ?: "Total —"
    val fg = when {
        avgTotal == null -> marketColors.subtleText
        avgTotal >= 65 -> marketColors.gain
        avgTotal >= 45 -> marketColors.signalAmber
        else -> marketColors.loss
    }
    AnimatedScoreBadgeSurface(
        valueKey = avgTotal,
        targetContainerColor = fg.copy(alpha = 0.14f),
        shape = RoundedCornerShape(6.dp),
        modifier = modifier.testTag("editor_total_score_badge")
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
            color = fg,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

/**
 * Inline live score-counter badge rendered in BOTH collapsed and expanded views of screener
 * condition sections 4 (FS), 7 (MAS), 10 (SS), 11 (RS), and 12 (MS).
 */
@Composable
fun InlineSectionScoreBadge(
    metric: UnifiedScoreMetric,
    cfg: ScreenerConditionConfig,
    modifier: Modifier = Modifier
) {
    val marketColors = LocalMarketColors.current
    val avgScore = rememberCachedAverageScore(metric)
    val badgeText = remember(metric, cfg.inlineScoreEnabled, cfg.inlineScoreOperator, cfg.inlineScoreThreshold, cfg.priceVsMaRules, avgScore) {
        if (cfg.inlineScoreEnabled) {
            "${metric.shortLabel} ${cfg.inlineScoreOperator.symbol} ${formatScoreThreshold(cfg.inlineScoreThreshold)}"
        } else if (metric == UnifiedScoreMetric.MAS) {
            val activeEmas = cfg.priceVsMaRules.count { it.enabled }
            val totalEmas = cfg.priceVsMaRules.size
            val masPart = avgScore?.let { "MAS $it" } ?: "MAS —"
            if (totalEmas > 0 && activeEmas > 0) "$activeEmas/$totalEmas EMAs • $masPart" else masPart
        } else {
            val valText = avgScore?.toString() ?: "—"
            "${metric.shortLabel} $valText"
        }
    }
    val tint = when {
        cfg.inlineScoreEnabled -> MaterialTheme.colorScheme.primary
        avgScore == null -> marketColors.subtleText
        avgScore >= 65 -> marketColors.gain
        avgScore >= 45 -> marketColors.signalAmber
        else -> marketColors.loss
    }
    AnimatedScoreBadgeSurface(
        valueKey = badgeText,
        targetContainerColor = tint.copy(alpha = if (cfg.inlineScoreEnabled) 0.16f else 0.12f),
        shape = RoundedCornerShape(5.dp),
        modifier = modifier.testTag("inline_section_badge_${metric.name.lowercase(Locale.US)}")
    ) {
        Text(
            text = badgeText,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp, fontWeight = FontWeight.Bold),
            color = tint,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.5.dp)
        )
    }
}

/**
 * Compact inline score threshold filter (`>=`, `>`, `<=`, `<`, value `0–100`) with one-tap
 * preset chips (`≥ 50`, `≥ 60`, `≥ 70`, `≥ 80`) embedded inside screener condition sections.
 */
@Composable
fun InlineScoreFilterStrip(
    metric: UnifiedScoreMetric,
    cfg: ScreenerConditionConfig,
    onUpdate: ((ScreenerConditionConfig) -> ScreenerConditionConfig) -> Unit,
    modifier: Modifier = Modifier
) {
    val marketColors = LocalMarketColors.current
    val metricKey = metric.name.lowercase(Locale.US)
    var textValue by remember(metric) { mutableStateOf(formatScoreThreshold(cfg.inlineScoreThreshold)) }
    LaunchedEffect(cfg.inlineScoreThreshold) {
        val parsed = textValue.toDoubleOrNull()
        if (parsed == null || abs(parsed - cfg.inlineScoreThreshold) > 1e-6) {
            textValue = formatScoreThreshold(cfg.inlineScoreThreshold)
        }
    }

    Surface(
        shape = RoundedCornerShape(9.dp),
        color = if (cfg.inlineScoreEnabled) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.22f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.28f)
        },
        border = BorderStroke(
            width = 1.dp,
            color = if (cfg.inlineScoreEnabled) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
            } else {
                marketColors.cardBorder
            }
        ),
        modifier = modifier
            .fillMaxWidth()
            .testTag("inline_score_strip_$metricKey")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(7.dp),
                    color = if (cfg.inlineScoreEnabled) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .height(28.dp)
                        .width(52.dp)
                        .clickable {
                            onUpdate { cur -> cur.copy(inlineScoreEnabled = !cur.inlineScoreEnabled) }
                        }
                        .testTag("inline_score_toggle_$metricKey")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = metric.shortLabel,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            fontWeight = FontWeight.Bold,
                            color = if (cfg.inlineScoreEnabled) {
                                MaterialTheme.colorScheme.onPrimary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 1
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(7.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .height(28.dp)
                        .width(44.dp)
                        .clickable {
                            val nextOp = nextComparisonOperator(cfg.inlineScoreOperator)
                            onUpdate { cur -> cur.copy(inlineScoreEnabled = true, inlineScoreOperator = nextOp) }
                        }
                        .testTag("inline_score_op_$metricKey")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = cfg.inlineScoreOperator.symbol,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                OutlinedTextField(
                    value = textValue,
                    onValueChange = { raw ->
                        val cleaned = raw.filter { it.isDigit() || it == '.' }
                        textValue = cleaned
                        cleaned.toDoubleOrNull()?.let { parsed ->
                            val clamped = parsed.coerceIn(0.0, 100.0)
                            onUpdate { cur ->
                                cur.copy(inlineScoreEnabled = true, inlineScoreThreshold = clamped)
                            }
                        }
                    },
                    singleLine = true,
                    placeholder = { Text("0–100", style = MaterialTheme.typography.labelSmall) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    textStyle = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("inline_score_input_$metricKey")
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Presets:",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                    color = marketColors.subtleText
                )
                INLINE_SCORE_PRESETS.forEach { preset ->
                    val isSelected = cfg.inlineScoreEnabled &&
                        cfg.inlineScoreOperator == PriceMaComparisonOperator.GTE &&
                        abs(cfg.inlineScoreThreshold - preset.toDouble()) < 1e-6
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.surface
                        },
                        border = BorderStroke(
                            1.dp,
                            if (isSelected) MaterialTheme.colorScheme.primary else marketColors.cardBorder
                        ),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .height(24.dp)
                            .clickable {
                                onUpdate { cur ->
                                    cur.copy(
                                        inlineScoreEnabled = true,
                                        inlineScoreOperator = PriceMaComparisonOperator.GTE,
                                        inlineScoreThreshold = preset.toDouble()
                                    )
                                }
                            }
                            .testTag("inline_score_preset_${metricKey}_$preset")
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.padding(horizontal = 8.dp)
                        ) {
                            Text(
                                text = "≥ $preset",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 9.5.sp,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.onPrimary
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            }
        }
    }
}
