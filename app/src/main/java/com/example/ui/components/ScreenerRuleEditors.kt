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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.ConditionLogic
import com.example.domain.model.ConditionMatchMode
import com.example.domain.model.FundamentalGrowthConditionRule
import com.example.domain.model.FundamentalGrowthMetric
import com.example.domain.model.FundamentalQualityTier
import com.example.domain.model.MaCrossConditionRule
import com.example.domain.model.MarketCapConditionRule
import com.example.domain.model.MovingAverageType
import com.example.domain.model.PriceComparisonOperator
import com.example.domain.model.PriceIndicatorConditionRule
import com.example.domain.model.PriceIndicatorLookback
import com.example.domain.model.PriceIndicatorOperand
import com.example.domain.model.PriceIndicatorRangeMode
import com.example.domain.model.PriceIndicatorSource
import com.example.domain.model.PriceIndicatorTimeframe
import com.example.domain.model.PriceMaComparisonOperator
import com.example.domain.model.PriceMaOperand
import com.example.domain.model.PriceVsMaConditionRule
import com.example.domain.model.RuleComparisonOperator
import com.example.domain.model.DynamicIndicatorMetric
import com.example.domain.model.DynamicIndicatorRule
import com.example.domain.model.ScoreRating
import com.example.domain.model.ScreenerConditionConfig
import com.example.domain.model.ScreenerMetricCatalog
import com.example.domain.model.ScreenerMetricEntry
import com.example.domain.model.TechnicalScoreConditionRule
import com.example.domain.model.VolumeConditionRule
import com.example.domain.model.VolumeGainerOperator
import com.example.domain.model.VolumeGainerPresetMetric
import com.example.domain.model.VolumeSmaConditionRule
import com.example.domain.model.Week52ConditionRule
import com.example.domain.model.defaultDown52WHighRules
import com.example.domain.model.defaultMarketCapRules
import com.example.domain.model.defaultUp52WLowRules
import com.example.domain.model.defaultVolumeSmaConditionRules
import com.example.ui.theme.LocalMarketColors
import androidx.compose.material3.HorizontalDivider
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

private const val MAX_RULES_PER_SECTION = 20
private val ruleIdCounter = AtomicInteger(100)
internal fun nextRuleId(prefix: String): String = "${prefix}_${System.currentTimeMillis()}_${ruleIdCounter.incrementAndGet()}"

private inline fun <T> List<T>.updateRuleById(
    targetId: String,
    idOf: (T) -> String,
    transform: (T) -> T
): List<T> = map { item -> if (idOf(item) == targetId) transform(item) else item }

private inline fun <T> List<T>.insertRuleAfterId(
    afterId: String,
    newItem: T,
    idOf: (T) -> String
): List<T> {
    if (size >= MAX_RULES_PER_SECTION) return this
    val index = indexOfFirst { idOf(it) == afterId }
    val mutable = toMutableList()
    if (index in indices) {
        mutable.add(index + 1, newItem)
    } else {
        mutable.add(newItem)
    }
    return mutable
}

private fun <T> List<T>.appendRuleCapped(newItem: T): List<T> =
    if (size >= MAX_RULES_PER_SECTION) this else this + newItem

internal val compactRuleTimeframes: List<ChartTimeframe> = listOf(
    ChartTimeframe.M5,
    ChartTimeframe.M15,
    ChartTimeframe.M30,
    ChartTimeframe.H1,
    ChartTimeframe.D1
)

internal val tsRuleTimeframes: List<ChartTimeframe> = listOf(
    ChartTimeframe.M1,
    ChartTimeframe.M5,
    ChartTimeframe.M10,
    ChartTimeframe.M15,
    ChartTimeframe.M30,
    ChartTimeframe.H1,
    ChartTimeframe.D1,
    ChartTimeframe.W1
)

internal fun ChartTimeframe.compactLabel(): String = when (this) {
    ChartTimeframe.M1 -> "1m"
    ChartTimeframe.M5 -> "5m"
    ChartTimeframe.M10 -> "10m"
    ChartTimeframe.M15 -> "15m"
    ChartTimeframe.M30 -> "30m"
    ChartTimeframe.H1 -> "1h"
    ChartTimeframe.D1 -> "Daily"
    ChartTimeframe.W1 -> "Weekly"
}

internal fun PriceIndicatorTimeframe.compactLabel(): String = when (this) {
    PriceIndicatorTimeframe.M1 -> "1m"
    PriceIndicatorTimeframe.M5 -> "5m"
    PriceIndicatorTimeframe.M10 -> "10m"
    PriceIndicatorTimeframe.M15 -> "15m"
    PriceIndicatorTimeframe.M30 -> "30m"
    PriceIndicatorTimeframe.H1 -> "1h"
    PriceIndicatorTimeframe.D1 -> "1D"
    PriceIndicatorTimeframe.W1 -> "1W"
    PriceIndicatorTimeframe.MO1 -> "1M"
}

internal fun formatCompactNumber(value: Double): String {
    if (!value.isFinite()) return "0"
    val asLong = value.toLong()
    return if (kotlin.math.abs(value - asLong.toDouble()) < 1e-6) {
        asLong.toString()
    } else {
        String.format(Locale.US, "%.2f", value).trimEnd('0').trimEnd('.')
    }
}

@Composable
internal fun GroupLogicBar(
    matchMode: ConditionMatchMode?,
    minMatchCount: Int,
    conditionCount: Int,
    onSelectMatchAll: () -> Unit,
    onSelectMatchAnyN: (Int) -> Unit,
    onAddRule: () -> Unit,
    addButtonLabel: String = "Add",
    testTagPrefix: String
) {
    val marketColors = LocalMarketColors.current
    val focusManager = LocalFocusManager.current
    val effectiveMode = matchMode ?: ConditionMatchMode.ALL
    val maxN = conditionCount.coerceAtLeast(1)
    val isMatchAnyActive = effectiveMode == ConditionMatchMode.AT_LEAST_N || effectiveMode == ConditionMatchMode.ANY
    val activeN = if (effectiveMode == ConditionMatchMode.ANY) {
        1
    } else {
        minMatchCount.coerceIn(1, maxN)
    }
    var matchAnyMenuExpanded by remember("${testTagPrefix}_match_any_n") { mutableStateOf(false) }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier
                .weight(1f, fill = false),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Group:",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                    color = marketColors.subtleText,
                    maxLines = 1,
                    softWrap = false
                )
                CompactTogglePill(
                    label = "Match ALL (AND)",
                    selected = effectiveMode == ConditionMatchMode.ALL,
                    onClick = onSelectMatchAll,
                    testTag = "${testTagPrefix}_mode_all"
                )
            }
            // Anchored outside horizontalScroll so DropdownMenu positions safely inside ModalBottomSheet
            Box {
                Surface(
                    shape = RoundedCornerShape(7.dp),
                    color = if (isMatchAnyActive) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                    border = BorderStroke(
                        1.dp,
                        if (isMatchAnyActive) MaterialTheme.colorScheme.primary else marketColors.cardBorder
                    ),
                    onClick = {
                        focusManager.clearFocus(force = true)
                        matchAnyMenuExpanded = true
                    },
                    modifier = Modifier
                        .height(26.dp)
                        .semantics { this.selected = isMatchAnyActive }
                        .testTag("${testTagPrefix}_mode_any")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(1.dp),
                        modifier = Modifier.padding(start = 7.dp, end = 3.dp)
                    ) {
                        Text(
                            text = if (isMatchAnyActive) "Match Any $activeN" else "Match Any N",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            fontWeight = if (isMatchAnyActive) FontWeight.Bold else FontWeight.Medium,
                            color = if (isMatchAnyActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            softWrap = false
                        )
                        Icon(
                            imageVector = Icons.Rounded.ArrowDropDown,
                            contentDescription = "Select minimum matching conditions",
                            tint = if (isMatchAnyActive) MaterialTheme.colorScheme.primary else marketColors.subtleText,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
                DropdownMenu(
                    expanded = matchAnyMenuExpanded,
                    onDismissRequest = { matchAnyMenuExpanded = false }
                ) {
                    (1..maxN).forEach { n ->
                        val isSelectedOption = isMatchAnyActive && activeN == n
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = "Match Any $n",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = if (isSelectedOption) FontWeight.Bold else FontWeight.Normal
                                )
                            },
                            trailingIcon = if (isSelectedOption) {
                                { Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(15.dp)) }
                            } else null,
                            onClick = {
                                matchAnyMenuExpanded = false
                                onSelectMatchAnyN(n)
                            },
                            modifier = Modifier.testTag("${testTagPrefix}_mode_any_$n")
                        )
                    }
                }
            }
        }
        Spacer(modifier = Modifier.width(6.dp))
        Surface(
            shape = RoundedCornerShape(7.dp),
            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
            onClick = onAddRule,
            modifier = Modifier
                .height(26.dp)
                .testTag("${testTagPrefix}_add_rule")
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier.padding(horizontal = 7.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = "Add condition",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(13.dp)
                )
                Text(
                    text = addButtonLabel,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}

@Composable
internal fun CompactTogglePill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    testTag: String
) {
    val marketColors = LocalMarketColors.current
    Surface(
        shape = RoundedCornerShape(7.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            1.dp,
            if (selected) MaterialTheme.colorScheme.primary else marketColors.cardBorder
        ),
        onClick = onClick,
        modifier = Modifier
            .height(26.dp)
            .semantics { this.selected = selected }
            .testTag(testTag)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 7.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
internal fun <T> CompactDropdownPill(
    selectedLabel: String,
    options: List<Pair<T, String>>,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    accent: Boolean = false,
    testTag: String
) {
    val marketColors = LocalMarketColors.current
    val focusManager = LocalFocusManager.current
    var expanded by remember(testTag) { mutableStateOf(false) }

    Box(modifier = modifier) {
        Surface(
            shape = RoundedCornerShape(7.dp),
            color = if (accent) {
                MaterialTheme.colorScheme.secondaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
            },
            border = BorderStroke(
                1.dp,
                if (accent) MaterialTheme.colorScheme.primary.copy(alpha = 0.55f) else marketColors.cardBorder
            ),
            onClick = {
                focusManager.clearFocus(force = true)
                expanded = true
            },
            modifier = Modifier
                .height(28.dp)
                .testTag(testTag)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(1.dp),
                modifier = Modifier.padding(start = 7.dp, end = 3.dp)
            ) {
                Text(
                    text = selectedLabel,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                    fontWeight = FontWeight.SemiBold,
                    color = if (accent) {
                        MaterialTheme.colorScheme.onSecondaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Icon(
                    imageVector = Icons.Rounded.ArrowDropDown,
                    contentDescription = "Select $selectedLabel",
                    tint = if (accent) MaterialTheme.colorScheme.primary else marketColors.subtleText,
                    modifier = Modifier.size(15.dp)
                )
            }
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            options.forEach { (value, label) ->
                DropdownMenuItem(
                    text = {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = if (label == selectedLabel) FontWeight.Bold else FontWeight.Normal
                        )
                    },
                    trailingIcon = if (label == selectedLabel) {
                        { Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(15.dp)) }
                    } else null,
                    onClick = {
                        expanded = false
                        onSelect(value)
                    }
                )
            }
        }
    }
}

@Composable
internal fun CompactNumberBox(
    value: Double,
    allowDecimal: Boolean,
    allowNegative: Boolean = false,
    minWidth: Dp = 44.dp,
    maxWidth: Dp = 74.dp,
    suffix: String? = null,
    onValueChanged: (Double) -> Unit,
    testTag: String
) {
    val marketColors = LocalMarketColors.current
    val safeValue = if (value.isFinite()) value else 0.0
    val formatted = remember(safeValue) { formatCompactNumber(safeValue) }
    var text by remember(testTag) { mutableStateOf(formatted) }
    var isFocused by remember(testTag) { mutableStateOf(false) }

    LaunchedEffect(formatted, isFocused) {
        if (!isFocused) {
            val currentParsed = text.toDoubleOrNull()
            if (currentParsed == null || kotlin.math.abs(currentParsed - safeValue) > 1e-6 || text.isEmpty()) {
                text = formatted
            }
        }
    }

    val safeMinWidth = minWidth.coerceAtLeast(32.dp)
    val safeMaxWidth = maxWidth.coerceAtLeast(safeMinWidth)
    val fieldMaxWidth = (safeMaxWidth - if (suffix != null) 22.dp else 10.dp).coerceAtLeast(24.dp)

    Surface(
        shape = RoundedCornerShape(7.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)),
        modifier = Modifier
            .height(28.dp)
            .widthIn(min = safeMinWidth, max = safeMaxWidth)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier.padding(horizontal = 5.dp)
        ) {
            BasicTextField(
                value = text,
                onValueChange = { raw ->
                    val filtered = buildString {
                        var hasDot = false
                        raw.forEachIndexed { idx, ch ->
                            when {
                                ch.isDigit() -> append(ch)
                                allowDecimal && ch == '.' && !hasDot -> {
                                    hasDot = true
                                    append(ch)
                                }
                                allowNegative && ch == '-' && idx == 0 -> append(ch)
                            }
                        }
                    }.take(9)
                    text = filtered
                    val parsed = filtered.toDoubleOrNull()
                    if (parsed != null && parsed.isFinite()) {
                        onValueChanged(parsed.coerceIn(-1e12, 1e12))
                    }
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = if (allowDecimal) KeyboardType.Decimal else KeyboardType.Number
                ),
                textStyle = TextStyle(
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                ),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                modifier = Modifier
                    .widthIn(min = 24.dp, max = fieldMaxWidth)
                    .onFocusChanged { focusState ->
                        isFocused = focusState.isFocused
                    }
                    .testTag(testTag)
            )
            if (suffix != null) {
                Text(
                    text = suffix,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = marketColors.subtleText,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
internal fun CompactIntBox(
    value: Int,
    minValue: Int = 1,
    maxValue: Int = 500,
    minWidth: Dp = 38.dp,
    onValueChanged: (Int) -> Unit,
    testTag: String
) {
    val lo = minOf(minValue, maxValue)
    val hi = maxOf(minValue, maxValue)
    CompactNumberBox(
        value = value.coerceIn(lo, hi).toDouble(),
        allowDecimal = false,
        minWidth = minWidth,
        maxWidth = 58.dp,
        onValueChanged = { d ->
            if (d.isFinite()) {
                val clamped = d.toLong().coerceIn(lo.toLong(), hi.toLong()).toInt()
                onValueChanged(clamped)
            }
        },
        testTag = testTag
    )
}

@Composable
internal fun RuleRowActions(
    onDuplicate: () -> Unit,
    onAddBelow: () -> Unit,
    onDelete: () -> Unit,
    canDelete: Boolean,
    testTagPrefix: String
) {
    val marketColors = LocalMarketColors.current
    val focusManager = LocalFocusManager.current
    Row(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Duplicate / Copy (=) button
        Surface(
            shape = RoundedCornerShape(6.dp),
            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
            onClick = {
                focusManager.clearFocus(force = true)
                onDuplicate()
            },
            modifier = Modifier
                .size(26.dp)
                .testTag("${testTagPrefix}_duplicate")
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Rounded.ContentCopy,
                    contentDescription = "Duplicate condition below",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(13.dp)
                )
            }
        }
        // Add (+) button
        Surface(
            shape = RoundedCornerShape(6.dp),
            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
            onClick = {
                focusManager.clearFocus(force = true)
                onAddBelow()
            },
            modifier = Modifier
                .size(26.dp)
                .testTag("${testTagPrefix}_add")
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = "Add condition",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(14.dp)
                )
            }
        }
        // Delete (×) button
        Surface(
            shape = RoundedCornerShape(6.dp),
            color = if (canDelete) {
                MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f)
            } else {
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
            },
            border = BorderStroke(
                1.dp,
                if (canDelete) MaterialTheme.colorScheme.error.copy(alpha = 0.4f) else marketColors.cardBorder
            ),
            onClick = {
                if (canDelete) {
                    focusManager.clearFocus(force = true)
                    onDelete()
                }
            },
            modifier = Modifier
                .size(26.dp)
                .testTag("${testTagPrefix}_delete")
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Delete condition",
                    tint = if (canDelete) MaterialTheme.colorScheme.error else marketColors.subtleText,
                    modifier = Modifier.size(13.dp)
                )
            }
        }
    }
}

@Composable
internal fun CompactRuleCard(
    enabled: Boolean,
    onToggleEnabled: () -> Unit,
    summaryLabel: String,
    actions: @Composable () -> Unit,
    testTag: String,
    content: @Composable () -> Unit
) {
    val marketColors = LocalMarketColors.current
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (enabled) {
            MaterialTheme.colorScheme.surface
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
        },
        border = BorderStroke(
            1.dp,
            if (enabled) MaterialTheme.colorScheme.primary.copy(alpha = 0.32f) else marketColors.cardBorder
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .weight(1f)
                        .clickable(onClick = onToggleEnabled)
                ) {
                    Box(
                        modifier = Modifier
                            .size(16.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(
                                if (enabled) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.surfaceVariant
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        if (enabled) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = "Rule active",
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(11.dp)
                            )
                        }
                    }
                    Text(
                        text = summaryLabel,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                        fontWeight = FontWeight.SemiBold,
                        color = if (enabled) MaterialTheme.colorScheme.primary else marketColors.subtleText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.width(6.dp))
                actions()
            }
            content()
        }
    }
}

@Composable
internal fun FormulaTokenText(text: String) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.height(28.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

// =========================================================================================
// 1. MARKET CAP EDITOR: Market Cap [between / > / <] [x] (and [y]) Cr
// =========================================================================================
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MarketCapSectionEditor(
    cfg: ScreenerConditionConfig,
    onUpdate: ((ScreenerConditionConfig) -> ScreenerConditionConfig) -> Unit
) {
    val rules = cfg.marketCapRules.ifEmpty { defaultMarketCapRules() }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        GroupLogicBar(
            matchMode = cfg.marketCapMatchMode,
            minMatchCount = cfg.marketCapMinMatchCount,
            conditionCount = rules.size,
            onSelectMatchAll = {
                onUpdate { it.copy(marketCapEnabled = true, marketCapMatchMode = ConditionMatchMode.ALL) }
            },
            onSelectMatchAnyN = { n ->
                onUpdate {
                    it.copy(
                        marketCapEnabled = true,
                        marketCapMatchMode = ConditionMatchMode.AT_LEAST_N,
                        marketCapMinMatchCount = n.coerceIn(1, rules.size.coerceAtLeast(1))
                    )
                }
            },
            onAddRule = {
                val newRule = MarketCapConditionRule(
                    id = nextRuleId("mcap"),
                    operator = RuleComparisonOperator.BETWEEN,
                    minCr = 1000.0,
                    maxCr = 50000.0
                )
                onUpdate { c ->
                    val live = c.marketCapRules.ifEmpty { defaultMarketCapRules() }
                    c.copy(marketCapEnabled = true, marketCapRules = live.appendRuleCapped(newRule))
                }
            },
            testTagPrefix = "mcap_group"
        )

        rules.forEachIndexed { ruleIndex, rule ->
            key("${ruleIndex}_${rule.id}") {
                val summary = when (rule.operator) {
                    RuleComparisonOperator.BETWEEN ->
                        "MCap between ${formatCompactNumber(rule.minCr)} and ${formatCompactNumber(rule.maxCr)} Cr"
                    RuleComparisonOperator.GREATER_THAN ->
                        "MCap > ₹${formatCompactNumber(rule.minCr)} Cr"
                    RuleComparisonOperator.LESS_THAN ->
                        "MCap < ₹${formatCompactNumber(rule.minCr)} Cr"
                }
                CompactRuleCard(
                    enabled = rule.enabled,
                    onToggleEnabled = {
                        onUpdate { c ->
                            val live = c.marketCapRules.ifEmpty { defaultMarketCapRules() }
                            c.copy(
                                marketCapEnabled = true,
                                marketCapRules = live.updateRuleById(rule.id, { it.id }) { it.copy(enabled = !it.enabled) }
                            )
                        }
                    },
                    summaryLabel = summary,
                    actions = {
                        RuleRowActions(
                            onDuplicate = {
                                val clone = rule.copy(id = nextRuleId("mcap"))
                                onUpdate { c ->
                                    val live = c.marketCapRules.ifEmpty { defaultMarketCapRules() }
                                    c.copy(
                                        marketCapEnabled = true,
                                        marketCapRules = live.insertRuleAfterId(rule.id, clone) { it.id }
                                    )
                                }
                            },
                            onAddBelow = {
                                val fresh = MarketCapConditionRule(
                                    id = nextRuleId("mcap"),
                                    operator = RuleComparisonOperator.BETWEEN,
                                    minCr = 1000.0,
                                    maxCr = 50000.0
                                )
                                onUpdate { c ->
                                    val live = c.marketCapRules.ifEmpty { defaultMarketCapRules() }
                                    c.copy(
                                        marketCapEnabled = true,
                                        marketCapRules = live.insertRuleAfterId(rule.id, fresh) { it.id }
                                    )
                                }
                            },
                            onDelete = {
                                onUpdate { c ->
                                    val live = c.marketCapRules.ifEmpty { defaultMarketCapRules() }
                                    val remaining = live.filterNot { it.id == rule.id }
                                    val nextRules = remaining.ifEmpty { defaultMarketCapRules() }
                                    c.copy(
                                        marketCapEnabled = remaining.isNotEmpty(),
                                        marketCapRules = nextRules,
                                        marketCapMinMatchCount = c.marketCapMinMatchCount.coerceIn(1, nextRules.size.coerceAtLeast(1))
                                    )
                                }
                            },
                            canDelete = rules.size > 1,
                            testTagPrefix = "mcap_rule_${rule.id}"
                        )
                    },
                    testTag = "mcap_rule_card_${rule.id}"
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        FormulaTokenText("Market Cap")
                        CompactDropdownPill(
                            selectedLabel = rule.operator.symbol,
                            options = listOf(
                                RuleComparisonOperator.GREATER_THAN to ">",
                                RuleComparisonOperator.LESS_THAN to "<",
                                RuleComparisonOperator.BETWEEN to "between"
                            ),
                            onSelect = { op ->
                                onUpdate { c ->
                                    val live = c.marketCapRules.ifEmpty { defaultMarketCapRules() }
                                    c.copy(
                                        marketCapEnabled = true,
                                        marketCapRules = live.updateRuleById(rule.id, { it.id }) { it.copy(operator = op) }
                                    )
                                }
                            },
                            accent = true,
                            testTag = "mcap_op_${rule.id}"
                        )
                        CompactNumberBox(
                            value = rule.minCr,
                            allowDecimal = true,
                            minWidth = 54.dp,
                            maxWidth = 86.dp,
                            onValueChanged = { v ->
                                onUpdate { c ->
                                    val live = c.marketCapRules.ifEmpty { defaultMarketCapRules() }
                                    c.copy(
                                        marketCapEnabled = true,
                                        marketCapRules = live.updateRuleById(rule.id, { it.id }) {
                                            it.copy(minCr = v.coerceAtLeast(0.0))
                                        }
                                    )
                                }
                            },
                            testTag = "mcap_min_${rule.id}"
                        )
                        if (rule.operator == RuleComparisonOperator.BETWEEN) {
                            FormulaTokenText("and")
                            CompactNumberBox(
                                value = rule.maxCr,
                                allowDecimal = true,
                                minWidth = 54.dp,
                                maxWidth = 86.dp,
                                onValueChanged = { v ->
                                    onUpdate { c ->
                                        val live = c.marketCapRules.ifEmpty { defaultMarketCapRules() }
                                        c.copy(
                                            marketCapEnabled = true,
                                            marketCapRules = live.updateRuleById(rule.id, { it.id }) {
                                                it.copy(maxCr = v.coerceAtLeast(0.0))
                                            }
                                        )
                                    }
                                },
                                testTag = "mcap_max_${rule.id}"
                            )
                        }
                        FormulaTokenText("Cr")
                    }
                }
            }
        }
    }
}

// =========================================================================================
// 2. VOLUME EDITOR: [Timeframe] Volume [> / <] (SMA [x]) * [y]
// =========================================================================================
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun VolumeSectionEditor(
    cfg: ScreenerConditionConfig,
    onUpdate: ((ScreenerConditionConfig) -> ScreenerConditionConfig) -> Unit
) {
    val hasRelVol = cfg.volumeRules.isNotEmpty()
    val hasVolSma = cfg.volumeSmaRules.isNotEmpty()
    val showRelVol = hasRelVol || !hasVolSma
    val rules = cfg.volumeRules.ifEmpty { com.example.domain.model.defaultVolumeConditionRules() }
    val offsetOptions = listOf(0 to "Curr", 1 to "1 ago", 2 to "2 ago", 3 to "3 ago", 5 to "5 ago")
    val marketColors = LocalMarketColors.current

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        // Unified #2 quick-add bar for Relative Volume vs Volume SMA(n)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (!hasRelVol) {
                Surface(
                    shape = RoundedCornerShape(7.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                    onClick = {
                        onUpdate { c ->
                            c.copy(
                                volumeEnabled = true,
                                volumeRules = com.example.domain.model.defaultVolumeConditionRules()
                            )
                        }
                    },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .height(28.dp)
                        .testTag("vol_add_rel_vol")
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 9.dp)) {
                        Text(
                            text = "+ Relative Vol",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            maxLines = 1
                        )
                    }
                }
            }
            if (!hasVolSma) {
                Surface(
                    shape = RoundedCornerShape(7.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                    onClick = {
                        onUpdate { c ->
                            c.copy(
                                volumeEnabled = true,
                                volumeSmaEnabled = true,
                                volumeSmaRules = defaultVolumeSmaConditionRules()
                            )
                        }
                    },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .height(28.dp)
                        .testTag("vol_add_vol_sma")
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 9.dp)) {
                        Text(
                            text = "+ Vol SMA(n) > Threshold",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            maxLines = 1
                        )
                    }
                }
            }
        }

        if (showRelVol) {
            if (hasVolSma) {
                Text(
                    text = "Relative Volume & Volume Gainer",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    fontWeight = FontWeight.Bold,
                    color = marketColors.subtleText
                )
            }
            GroupLogicBar(
                matchMode = cfg.volumeRulesMatchMode,
                minMatchCount = cfg.volumeRulesMinMatchCount,
                conditionCount = rules.size,
                onSelectMatchAll = {
                    onUpdate { c ->
                        val live = c.volumeRules.ifEmpty { com.example.domain.model.defaultVolumeConditionRules() }
                        c.copy(volumeEnabled = true, volumeRules = live, volumeRulesMatchMode = ConditionMatchMode.ALL)
                    }
                },
                onSelectMatchAnyN = { n ->
                    onUpdate { c ->
                        val live = c.volumeRules.ifEmpty { com.example.domain.model.defaultVolumeConditionRules() }
                        c.copy(
                            volumeEnabled = true,
                            volumeRules = live,
                            volumeRulesMatchMode = ConditionMatchMode.AT_LEAST_N,
                            volumeRulesMinMatchCount = n.coerceIn(1, live.size.coerceAtLeast(1))
                        )
                    }
                },
                onAddRule = {
                    val newRule = VolumeConditionRule(
                        id = nextRuleId("vol"),
                        candlesAgo = 1,
                        smaPeriod = 20,
                        multiplier = 2.0,
                        timeframe = ChartTimeframe.D1,
                        operator = RuleComparisonOperator.GREATER_THAN
                    )
                    onUpdate { c ->
                        val live = c.volumeRules.ifEmpty { com.example.domain.model.defaultVolumeConditionRules() }
                        c.copy(volumeEnabled = true, volumeRules = live.appendRuleCapped(newRule))
                    }
                },
                testTagPrefix = "vol_group"
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Quick Presets:",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    fontWeight = FontWeight.SemiBold,
                    color = marketColors.subtleText,
                    maxLines = 1,
                    softWrap = false
                )
                Surface(
                    shape = RoundedCornerShape(7.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)),
                    onClick = {
                        val defaultTf = com.example.data.repository.VgTimeframe.M15
                        val newRule = VolumeConditionRule(
                            id = nextRuleId("vg"),
                            candlesAgo = 1,
                            smaPeriod = 20,
                            multiplier = 1.0,
                            timeframe = defaultTf.toChartTimeframe(),
                            operator = RuleComparisonOperator.GREATER_THAN,
                            vgMetric = VolumeGainerPresetMetric.VG_SCORE_15M,
                            vgOperator = VolumeGainerOperator.GT,
                            vgThreshold = 65.0
                        )
                        onUpdate { c ->
                            val live = c.volumeRules.ifEmpty { com.example.domain.model.defaultVolumeConditionRules() }
                            c.copy(volumeEnabled = true, volumeRules = live.appendRuleCapped(newRule))
                        }
                    },
                    modifier = Modifier
                        .height(26.dp)
                        .testTag("vol_vg_preset_mtf")
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.padding(horizontal = 8.dp)
                    ) {
                        Text(
                            text = "+ VG (TF) > n%",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
                VolumeGainerPresetMetric.legacyPresets.forEach { preset ->
                    Surface(
                        shape = RoundedCornerShape(7.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                        onClick = {
                            val newRule = VolumeConditionRule(
                                id = nextRuleId("vg"),
                                candlesAgo = 1,
                                smaPeriod = preset.smaPeriod,
                                multiplier = 1.0,
                                timeframe = ChartTimeframe.D1,
                                operator = RuleComparisonOperator.GREATER_THAN,
                                vgMetric = preset,
                                vgOperator = VolumeGainerOperator.GT,
                                vgThreshold = preset.defaultThreshold
                            )
                            onUpdate { c ->
                                val live = c.volumeRules.ifEmpty { com.example.domain.model.defaultVolumeConditionRules() }
                                c.copy(volumeEnabled = true, volumeRules = live.appendRuleCapped(newRule))
                            }
                        },
                        modifier = Modifier
                            .height(26.dp)
                            .testTag("vol_vg_preset_${preset.name.lowercase(Locale.US)}")
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.padding(horizontal = 8.dp)
                        ) {
                            Text(
                                text = preset.label,
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            }

            rules.forEachIndexed { ruleIndex, rule ->
            key("${ruleIndex}_${rule.id}") {
                val vgMetric = rule.vgMetric
                if (vgMetric != null && vgMetric.isMtfVgScore) {
                    val currentTf = vgMetric.vgTimeframeKey?.let {
                        com.example.data.repository.VgTimeframe.fromLabel(it)
                    } ?: com.example.data.repository.VgTimeframe.M15
                    val vgOp = rule.vgOperator ?: VolumeGainerOperator.GT
                    val vgThreshold = (rule.vgThreshold ?: 65.0).coerceIn(0.0, 100.0)
                    val summary = "VG (${currentTf.dropdownLabel}) ${vgOp.symbol} ${formatCompactNumber(vgThreshold)}%"
                    CompactRuleCard(
                        enabled = rule.enabled,
                        onToggleEnabled = {
                            onUpdate { c ->
                                val live = c.volumeRules.ifEmpty { com.example.domain.model.defaultVolumeConditionRules() }
                                c.copy(
                                    volumeEnabled = true,
                                    volumeRules = live.updateRuleById(rule.id, { it.id }) { it.copy(enabled = !it.enabled) }
                                )
                            }
                        },
                        summaryLabel = summary,
                        actions = {
                            RuleRowActions(
                                onDuplicate = {
                                    val clone = rule.copy(id = nextRuleId("vg"))
                                    onUpdate { c ->
                                        val live = c.volumeRules.ifEmpty { com.example.domain.model.defaultVolumeConditionRules() }
                                        c.copy(
                                            volumeEnabled = true,
                                            volumeRules = live.insertRuleAfterId(rule.id, clone) { it.id }
                                        )
                                    }
                                },
                                onAddBelow = {
                                    val fresh = VolumeConditionRule(
                                        id = nextRuleId("vg"),
                                        candlesAgo = 1,
                                        smaPeriod = 20,
                                        multiplier = 1.0,
                                        timeframe = currentTf.toChartTimeframe(),
                                        operator = RuleComparisonOperator.GREATER_THAN,
                                        vgMetric = vgMetric,
                                        vgOperator = VolumeGainerOperator.GT,
                                        vgThreshold = 65.0
                                    )
                                    onUpdate { c ->
                                        val live = c.volumeRules.ifEmpty { com.example.domain.model.defaultVolumeConditionRules() }
                                        c.copy(
                                            volumeEnabled = true,
                                            volumeRules = live.insertRuleAfterId(rule.id, fresh) { it.id }
                                        )
                                    }
                                },
                                onDelete = {
                                    onUpdate { c ->
                                        val live = c.volumeRules.ifEmpty { com.example.domain.model.defaultVolumeConditionRules() }
                                        val remaining = live.filterNot { it.id == rule.id }
                                        if (remaining.isEmpty() && c.volumeSmaRules.isNotEmpty()) {
                                            c.copy(
                                                volumeEnabled = true,
                                                volumeRules = emptyList(),
                                                volumeRulesMinMatchCount = 1
                                            )
                                        } else {
                                            val nextRules = remaining.ifEmpty {
                                                com.example.domain.model.defaultVolumeConditionRules()
                                            }
                                            c.copy(
                                                volumeEnabled = remaining.isNotEmpty() || c.volumeSmaRules.isNotEmpty(),
                                                volumeRules = nextRules,
                                                volumeRulesMinMatchCount = c.volumeRulesMinMatchCount.coerceIn(1, nextRules.size.coerceAtLeast(1))
                                            )
                                        }
                                    }
                                },
                                canDelete = rules.size > 1 || hasVolSma,
                                testTagPrefix = "vol_rule_${rule.id}"
                            )
                        },
                        testTag = "vol_rule_card_${rule.id}"
                    ) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                                modifier = Modifier.height(26.dp)
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.padding(horizontal = 7.dp)
                                ) {
                                    Text(
                                        text = "VG",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold
                                        ),
                                        color = MaterialTheme.colorScheme.primary,
                                        maxLines = 1
                                    )
                                }
                            }
                            CompactDropdownPill(
                                selectedLabel = currentTf.dropdownLabel,
                                options = com.example.data.repository.VgTimeframe.entries.map { it to it.dropdownLabel },
                                onSelect = { tf ->
                                    val mappedMetric = VolumeGainerPresetMetric.fromVgTimeframeKey(tf.key)
                                    onUpdate { c ->
                                        val live = c.volumeRules.ifEmpty { com.example.domain.model.defaultVolumeConditionRules() }
                                        c.copy(
                                            volumeEnabled = true,
                                            volumeRules = live.updateRuleById(rule.id, { it.id }) {
                                                it.copy(
                                                    vgMetric = mappedMetric,
                                                    timeframe = tf.toChartTimeframe()
                                                )
                                            }
                                        )
                                    }
                                },
                                accent = true,
                                testTag = "vol_vg_tf_${rule.id}"
                            )
                            CompactDropdownPill(
                                selectedLabel = vgOp.label,
                                options = VolumeGainerOperator.entries.map { it to it.label },
                                onSelect = { op ->
                                    onUpdate { c ->
                                        val live = c.volumeRules.ifEmpty { com.example.domain.model.defaultVolumeConditionRules() }
                                        c.copy(
                                            volumeEnabled = true,
                                            volumeRules = live.updateRuleById(rule.id, { it.id }) {
                                                it.copy(vgOperator = op)
                                            }
                                        )
                                    }
                                },
                                accent = true,
                                testTag = "vol_vg_op_${rule.id}"
                            )
                            CompactNumberBox(
                                value = vgThreshold,
                                allowDecimal = true,
                                allowNegative = false,
                                minWidth = 52.dp,
                                maxWidth = 82.dp,
                                suffix = "%",
                                onValueChanged = { next ->
                                    onUpdate { c ->
                                        val live = c.volumeRules.ifEmpty { com.example.domain.model.defaultVolumeConditionRules() }
                                        c.copy(
                                            volumeEnabled = true,
                                            volumeRules = live.updateRuleById(rule.id, { it.id }) {
                                                it.copy(vgThreshold = next.coerceIn(0.0, 100.0))
                                            }
                                        )
                                    }
                                },
                                testTag = "vol_vg_val_${rule.id}"
                            )
                        }
                    }
                } else if (vgMetric != null) {
                    val vgOp = rule.vgOperator ?: VolumeGainerOperator.GT
                    val vgThreshold = rule.vgThreshold ?: vgMetric.defaultThreshold
                    val unitSuffix = if (vgMetric.isPercent) "%" else ""
                    val summary = "${vgMetric.shortLabel} ${vgOp.symbol} ${formatCompactNumber(vgThreshold)}$unitSuffix"
                    CompactRuleCard(
                        enabled = rule.enabled,
                        onToggleEnabled = {
                            onUpdate { c ->
                                val live = c.volumeRules.ifEmpty { com.example.domain.model.defaultVolumeConditionRules() }
                                c.copy(
                                    volumeEnabled = true,
                                    volumeRules = live.updateRuleById(rule.id, { it.id }) { it.copy(enabled = !it.enabled) }
                                )
                            }
                        },
                        summaryLabel = summary,
                        actions = {
                            RuleRowActions(
                                onDuplicate = {
                                    val clone = rule.copy(id = nextRuleId("vg"))
                                    onUpdate { c ->
                                        val live = c.volumeRules.ifEmpty { com.example.domain.model.defaultVolumeConditionRules() }
                                        c.copy(
                                            volumeEnabled = true,
                                            volumeRules = live.insertRuleAfterId(rule.id, clone) { it.id }
                                        )
                                    }
                                },
                                onAddBelow = {
                                    val fresh = VolumeConditionRule(
                                        id = nextRuleId("vg"),
                                        candlesAgo = 1,
                                        smaPeriod = vgMetric.smaPeriod,
                                        multiplier = 1.0,
                                        timeframe = ChartTimeframe.D1,
                                        operator = RuleComparisonOperator.GREATER_THAN,
                                        vgMetric = vgMetric,
                                        vgOperator = VolumeGainerOperator.GT,
                                        vgThreshold = vgMetric.defaultThreshold
                                    )
                                    onUpdate { c ->
                                        val live = c.volumeRules.ifEmpty { com.example.domain.model.defaultVolumeConditionRules() }
                                        c.copy(
                                            volumeEnabled = true,
                                            volumeRules = live.insertRuleAfterId(rule.id, fresh) { it.id }
                                        )
                                    }
                                },
                                onDelete = {
                                    onUpdate { c ->
                                        val live = c.volumeRules.ifEmpty { com.example.domain.model.defaultVolumeConditionRules() }
                                        val remaining = live.filterNot { it.id == rule.id }
                                        if (remaining.isEmpty() && c.volumeSmaRules.isNotEmpty()) {
                                            c.copy(
                                                volumeEnabled = true,
                                                volumeRules = emptyList(),
                                                volumeRulesMinMatchCount = 1
                                            )
                                        } else {
                                            val nextRules = remaining.ifEmpty {
                                                com.example.domain.model.defaultVolumeConditionRules()
                                            }
                                            c.copy(
                                                volumeEnabled = remaining.isNotEmpty() || c.volumeSmaRules.isNotEmpty(),
                                                volumeRules = nextRules,
                                                volumeRulesMinMatchCount = c.volumeRulesMinMatchCount.coerceIn(1, nextRules.size.coerceAtLeast(1))
                                            )
                                        }
                                    }
                                },
                                canDelete = rules.size > 1 || hasVolSma,
                                testTagPrefix = "vol_rule_${rule.id}"
                            )
                        },
                        testTag = "vol_rule_card_${rule.id}"
                    ) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            CompactDropdownPill(
                                selectedLabel = vgMetric.label,
                                options = VolumeGainerPresetMetric.legacyPresets.map { it to it.label },
                                onSelect = { selected ->
                                    onUpdate { c ->
                                        val live = c.volumeRules.ifEmpty { com.example.domain.model.defaultVolumeConditionRules() }
                                        c.copy(
                                            volumeEnabled = true,
                                            volumeRules = live.updateRuleById(rule.id, { it.id }) {
                                                val nextThreshold = if (!selected.isPercent &&
                                                    (it.vgThreshold == null || it.vgThreshold !in 0.0..100.0)
                                                ) {
                                                    selected.defaultThreshold
                                                } else {
                                                    it.vgThreshold ?: selected.defaultThreshold
                                                }
                                                it.copy(
                                                    vgMetric = selected,
                                                    smaPeriod = selected.smaPeriod,
                                                    vgThreshold = nextThreshold
                                                )
                                            }
                                        )
                                    }
                                },
                                accent = true,
                                testTag = "vol_vg_metric_${rule.id}"
                            )
                            CompactDropdownPill(
                                selectedLabel = vgOp.label,
                                options = VolumeGainerOperator.entries.map { it to it.label },
                                onSelect = { op ->
                                    onUpdate { c ->
                                        val live = c.volumeRules.ifEmpty { com.example.domain.model.defaultVolumeConditionRules() }
                                        c.copy(
                                            volumeEnabled = true,
                                            volumeRules = live.updateRuleById(rule.id, { it.id }) {
                                                it.copy(vgOperator = op)
                                            }
                                        )
                                    }
                                },
                                accent = true,
                                testTag = "vol_vg_op_${rule.id}"
                            )
                            CompactNumberBox(
                                value = vgThreshold,
                                allowDecimal = true,
                                allowNegative = vgMetric.isPercent,
                                minWidth = 50.dp,
                                maxWidth = 82.dp,
                                suffix = if (vgMetric.isPercent) "%" else null,
                                onValueChanged = { next ->
                                    onUpdate { c ->
                                        val live = c.volumeRules.ifEmpty { com.example.domain.model.defaultVolumeConditionRules() }
                                        c.copy(
                                            volumeEnabled = true,
                                            volumeRules = live.updateRuleById(rule.id, { it.id }) {
                                                it.copy(
                                                    vgThreshold = if (vgMetric.isPercent) next else next.coerceIn(0.0, 100.0)
                                                )
                                            }
                                        )
                                    }
                                },
                                testTag = "vol_vg_val_${rule.id}"
                            )
                        }
                    }
                } else {
                val opSym = if (rule.operator == RuleComparisonOperator.LESS_THAN) "<" else ">"
                val summary = "${rule.timeframe.compactLabel()} Vol $opSym (SMA ${rule.smaPeriod}) * ${formatCompactNumber(rule.multiplier)}"
                CompactRuleCard(
                    enabled = rule.enabled,
                    onToggleEnabled = {
                        onUpdate { c ->
                            val live = c.volumeRules.ifEmpty { com.example.domain.model.defaultVolumeConditionRules() }
                            c.copy(
                                volumeEnabled = true,
                                volumeRules = live.updateRuleById(rule.id, { it.id }) { it.copy(enabled = !it.enabled) }
                            )
                        }
                    },
                    summaryLabel = summary,
                    actions = {
                        RuleRowActions(
                            onDuplicate = {
                                val clone = rule.copy(id = nextRuleId("vol"))
                                onUpdate { c ->
                                    val live = c.volumeRules.ifEmpty { com.example.domain.model.defaultVolumeConditionRules() }
                                    c.copy(
                                        volumeEnabled = true,
                                        volumeRules = live.insertRuleAfterId(rule.id, clone) { it.id }
                                    )
                                }
                            },
                            onAddBelow = {
                                val fresh = VolumeConditionRule(
                                    id = nextRuleId("vol"),
                                    candlesAgo = 1,
                                    smaPeriod = 20,
                                    multiplier = 2.0,
                                    timeframe = ChartTimeframe.D1
                                )
                                onUpdate { c ->
                                    val live = c.volumeRules.ifEmpty { com.example.domain.model.defaultVolumeConditionRules() }
                                    c.copy(
                                        volumeEnabled = true,
                                        volumeRules = live.insertRuleAfterId(rule.id, fresh) { it.id }
                                    )
                                }
                            },
                            onDelete = {
                                onUpdate { c ->
                                    val live = c.volumeRules.ifEmpty { com.example.domain.model.defaultVolumeConditionRules() }
                                    val remaining = live.filterNot { it.id == rule.id }
                                    if (remaining.isEmpty() && c.volumeSmaRules.isNotEmpty()) {
                                        c.copy(
                                            volumeEnabled = true,
                                            volumeRules = emptyList(),
                                            volumeRulesMinMatchCount = 1
                                        )
                                    } else {
                                        val nextRules = remaining.ifEmpty {
                                            com.example.domain.model.defaultVolumeConditionRules()
                                        }
                                        c.copy(
                                            volumeEnabled = remaining.isNotEmpty() || c.volumeSmaRules.isNotEmpty(),
                                            volumeRules = nextRules,
                                            volumeRulesMinMatchCount = c.volumeRulesMinMatchCount.coerceIn(1, nextRules.size.coerceAtLeast(1))
                                        )
                                    }
                                }
                            },
                            canDelete = rules.size > 1 || hasVolSma,
                            testTagPrefix = "vol_rule_${rule.id}"
                        )
                    },
                    testTag = "vol_rule_card_${rule.id}"
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        CompactDropdownPill(
                            selectedLabel = rule.timeframe.compactLabel(),
                            options = compactRuleTimeframes.map { it to it.compactLabel() },
                            onSelect = { tf ->
                                onUpdate { c ->
                                    val live = c.volumeRules.ifEmpty { com.example.domain.model.defaultVolumeConditionRules() }
                                    c.copy(
                                        volumeEnabled = true,
                                        volumeRules = live.updateRuleById(rule.id, { it.id }) { it.copy(timeframe = tf) }
                                    )
                                }
                            },
                            accent = true,
                            testTag = "vol_tf_${rule.id}"
                        )
                        FormulaTokenText("Vol")
                        CompactDropdownPill(
                            selectedLabel = opSym,
                            options = listOf(
                                RuleComparisonOperator.GREATER_THAN to ">",
                                RuleComparisonOperator.LESS_THAN to "<"
                            ),
                            onSelect = { op ->
                                onUpdate { c ->
                                    val live = c.volumeRules.ifEmpty { com.example.domain.model.defaultVolumeConditionRules() }
                                    c.copy(
                                        volumeEnabled = true,
                                        volumeRules = live.updateRuleById(rule.id, { it.id }) { it.copy(operator = op) }
                                    )
                                }
                            },
                            accent = true,
                            testTag = "vol_op_${rule.id}"
                        )
                        FormulaTokenText("(SMA")
                        CompactIntBox(
                            value = rule.smaPeriod,
                            minValue = 1,
                            maxValue = 200,
                            onValueChanged = { p ->
                                onUpdate { c ->
                                    val live = c.volumeRules.ifEmpty { com.example.domain.model.defaultVolumeConditionRules() }
                                    c.copy(
                                        volumeEnabled = true,
                                        volumeRules = live.updateRuleById(rule.id, { it.id }) { it.copy(smaPeriod = p) }
                                    )
                                }
                            },
                            testTag = "vol_sma_${rule.id}"
                        )
                        FormulaTokenText(") *")
                        CompactNumberBox(
                            value = rule.multiplier,
                            allowDecimal = true,
                            minWidth = 42.dp,
                            maxWidth = 64.dp,
                            onValueChanged = { m ->
                                onUpdate { c ->
                                    val live = c.volumeRules.ifEmpty { com.example.domain.model.defaultVolumeConditionRules() }
                                    c.copy(
                                        volumeEnabled = true,
                                        volumeRules = live.updateRuleById(rule.id, { it.id }) {
                                            it.copy(multiplier = m.coerceAtLeast(0.1))
                                        }
                                    )
                                }
                            },
                            testTag = "vol_mult_${rule.id}"
                        )
                        CompactDropdownPill(
                            selectedLabel = offsetOptions.firstOrNull { it.first == rule.candlesAgo }?.second
                                ?: "${rule.candlesAgo} ago",
                            options = offsetOptions,
                            onSelect = { ago ->
                                onUpdate { c ->
                                    val live = c.volumeRules.ifEmpty { com.example.domain.model.defaultVolumeConditionRules() }
                                    c.copy(
                                        volumeEnabled = true,
                                        volumeRules = live.updateRuleById(rule.id, { it.id }) { it.copy(candlesAgo = ago) }
                                    )
                                }
                            },
                            testTag = "vol_offset_${rule.id}"
                        )
                    }
                }
                }
            }
        }
        } // end if (showRelVol)

        if (hasVolSma) {
            if (showRelVol) {
                HorizontalDivider(
                    color = marketColors.cardBorder.copy(alpha = 0.55f),
                    modifier = Modifier.padding(vertical = 2.dp)
                )
            }
            Text(
                text = "Volume SMA(n) Threshold",
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                fontWeight = FontWeight.Bold,
                color = marketColors.subtleText
            )
            VolumeSmaSectionEditor(
                cfg = cfg,
                onUpdate = onUpdate,
                allowClearAll = hasRelVol
            )
        }
    }
}

// =========================================================================================
// 3. TECHNICAL SCORE EDITOR (Compact dropdowns replacing bulky 9-button grid)
// =========================================================================================
private enum class TechScoreTargetOption(
    val label: String,
    val ratings: List<ScoreRating>,
    val isNumericScore: Boolean = false
) {
    STRONG_BUY("Strong Buy", listOf(ScoreRating.STRONG_BUY)),
    BUY("Buy", listOf(ScoreRating.BUY)),
    BUY_OR_SB("Buy / Strong Buy", listOf(ScoreRating.STRONG_BUY, ScoreRating.BUY)),
    BUY_SB_NEUTRAL("Buy / SB / Neutral", listOf(ScoreRating.STRONG_BUY, ScoreRating.BUY, ScoreRating.NEUTRAL)),
    NEUTRAL("Neutral", listOf(ScoreRating.NEUTRAL)),
    SELL("Sell", listOf(ScoreRating.SELL)),
    STRONG_SELL("Strong Sell", listOf(ScoreRating.STRONG_SELL)),
    NUMERIC_SCORE("Score (0–100)", emptyList(), isNumericScore = true)
}

private fun TechnicalScoreConditionRule.resolveTargetOption(): TechScoreTargetOption {
    if (minScore != null) return TechScoreTargetOption.NUMERIC_SCORE
    val set = ratings.toSet()
    return TechScoreTargetOption.entries.firstOrNull {
        !it.isNumericScore && it.ratings.toSet() == set
    } ?: TechScoreTargetOption.BUY_SB_NEUTRAL
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TechnicalScoreSectionEditor(
    cfg: ScreenerConditionConfig,
    onUpdate: ((ScreenerConditionConfig) -> ScreenerConditionConfig) -> Unit
) {
    val rules = cfg.technicalScoreRules.ifEmpty { listOf(TechnicalScoreConditionRule(id = "ts_1")) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        GroupLogicBar(
            matchMode = cfg.technicalScoreMatchMode,
            minMatchCount = cfg.technicalScoreMinMatchCount,
            conditionCount = rules.size,
            onSelectMatchAll = {
                onUpdate { it.copy(technicalScoreEnabled = true, technicalScoreMatchMode = ConditionMatchMode.ALL) }
            },
            onSelectMatchAnyN = { n ->
                onUpdate {
                    it.copy(
                        technicalScoreEnabled = true,
                        technicalScoreMatchMode = ConditionMatchMode.AT_LEAST_N,
                        technicalScoreMinMatchCount = n.coerceIn(1, rules.size.coerceAtLeast(1))
                    )
                }
            },
            onAddRule = {
                val newRule = TechnicalScoreConditionRule(
                    id = nextRuleId("ts"),
                    timeframe = ChartTimeframe.M15,
                    ratings = listOf(ScoreRating.STRONG_BUY, ScoreRating.BUY)
                )
                onUpdate { c ->
                    c.copy(
                        technicalScoreEnabled = true,
                        technicalScoreRules = c.technicalScoreRules.appendRuleCapped(newRule)
                    )
                }
            },
            testTagPrefix = "ts_group"
        )

        rules.forEachIndexed { ruleIndex, rule ->
            key("${ruleIndex}_${rule.id}") {
                val targetOption = rule.resolveTargetOption()
                val opSym = if (rule.operator == RuleComparisonOperator.LESS_THAN) "<" else ">"
                val summary = if (rule.minScore != null) {
                    "${rule.timeframe.compactLabel()} Tech Score $opSym ${rule.minScore}"
                } else {
                    "${rule.timeframe.compactLabel()} TS: ${targetOption.label}"
                }

                CompactRuleCard(
                    enabled = rule.enabled,
                    onToggleEnabled = {
                        onUpdate { c ->
                            c.copy(
                                technicalScoreEnabled = true,
                                technicalScoreRules = c.technicalScoreRules.updateRuleById(rule.id, { it.id }) {
                                    it.copy(enabled = !it.enabled)
                                }
                            )
                        }
                    },
                    summaryLabel = summary,
                    actions = {
                        RuleRowActions(
                            onDuplicate = {
                                val clone = rule.copy(id = nextRuleId("ts"))
                                onUpdate { c ->
                                    c.copy(
                                        technicalScoreEnabled = true,
                                        technicalScoreRules = c.technicalScoreRules.insertRuleAfterId(rule.id, clone) { it.id }
                                    )
                                }
                            },
                            onAddBelow = {
                                val fresh = TechnicalScoreConditionRule(
                                    id = nextRuleId("ts"),
                                    timeframe = ChartTimeframe.D1,
                                    ratings = listOf(ScoreRating.STRONG_BUY, ScoreRating.BUY)
                                )
                                onUpdate { c ->
                                    c.copy(
                                        technicalScoreEnabled = true,
                                        technicalScoreRules = c.technicalScoreRules.insertRuleAfterId(rule.id, fresh) { it.id }
                                    )
                                }
                            },
                            onDelete = {
                                onUpdate { c ->
                                    val remaining = c.technicalScoreRules.filterNot { it.id == rule.id }
                                    val nextRules = remaining.ifEmpty {
                                        listOf(TechnicalScoreConditionRule(id = "ts_1"))
                                    }
                                    c.copy(
                                        technicalScoreEnabled = remaining.isNotEmpty(),
                                        technicalScoreRules = nextRules,
                                        technicalScoreMinMatchCount = c.technicalScoreMinMatchCount.coerceIn(1, nextRules.size.coerceAtLeast(1))
                                    )
                                }
                            },
                            canDelete = rules.size > 1,
                            testTagPrefix = "ts_rule_${rule.id}"
                        )
                    },
                    testTag = "ts_rule_card_${rule.id}"
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        CompactDropdownPill(
                            selectedLabel = rule.timeframe.compactLabel(),
                            options = tsRuleTimeframes.map { it to it.compactLabel() },
                            onSelect = { tf ->
                                onUpdate { c ->
                                    c.copy(
                                        technicalScoreEnabled = true,
                                        technicalScoreRules = c.technicalScoreRules.updateRuleById(rule.id, { it.id }) {
                                            it.copy(timeframe = tf)
                                        }
                                    )
                                }
                            },
                            accent = true,
                            testTag = "ts_tf_${rule.id}"
                        )
                        CompactDropdownPill(
                            selectedLabel = targetOption.label,
                            options = TechScoreTargetOption.entries.map { it to it.label },
                            onSelect = { chosen ->
                                onUpdate { c ->
                                    c.copy(
                                        technicalScoreEnabled = true,
                                        technicalScoreRules = c.technicalScoreRules.updateRuleById(rule.id, { it.id }) {
                                            if (chosen.isNumericScore) {
                                                it.copy(minScore = it.minScore ?: 60, ratings = emptyList())
                                            } else {
                                                it.copy(minScore = null, ratings = chosen.ratings)
                                            }
                                        }
                                    )
                                }
                            },
                            testTag = "ts_target_${rule.id}"
                        )
                        if (rule.minScore != null) {
                            CompactDropdownPill(
                                selectedLabel = opSym,
                                options = listOf(
                                    RuleComparisonOperator.GREATER_THAN to ">",
                                    RuleComparisonOperator.LESS_THAN to "<"
                                ),
                                onSelect = { op ->
                                    onUpdate { c ->
                                        c.copy(
                                            technicalScoreEnabled = true,
                                            technicalScoreRules = c.technicalScoreRules.updateRuleById(rule.id, { it.id }) {
                                                it.copy(operator = op)
                                            }
                                        )
                                    }
                                },
                                accent = true,
                                testTag = "ts_op_${rule.id}"
                            )
                            CompactIntBox(
                                value = rule.minScore,
                                minValue = 0,
                                maxValue = 100,
                                onValueChanged = { score ->
                                    onUpdate { c ->
                                        c.copy(
                                            technicalScoreEnabled = true,
                                            technicalScoreRules = c.technicalScoreRules.updateRuleById(rule.id, { it.id }) {
                                                it.copy(minScore = score)
                                            }
                                        )
                                    }
                                },
                                testTag = "ts_score_${rule.id}"
                            )
                        }
                    }
                }
            }
        }
    }
}

// =========================================================================================
// 4. FUNDAMENTAL SCORE EDITOR (Compact Tier Dropdown + Dynamic Growth Formula Rows)
// =========================================================================================
private enum class FundamentalTierPreset(
    val label: String,
    val tiers: List<FundamentalQualityTier>
) {
    ANY("Any Tier", emptyList()),
    ABOVE_AVG_PLUS("Above Avg & Better", listOf(FundamentalQualityTier.ABOVE_AVERAGE, FundamentalQualityTier.GOOD, FundamentalQualityTier.VERY_GOOD, FundamentalQualityTier.EXCELLENT)),
    GOOD_PLUS("Good & Better", listOf(FundamentalQualityTier.GOOD, FundamentalQualityTier.VERY_GOOD, FundamentalQualityTier.EXCELLENT)),
    VERY_GOOD_PLUS("Very Good & Excellent", listOf(FundamentalQualityTier.VERY_GOOD, FundamentalQualityTier.EXCELLENT)),
    EXCELLENT_ONLY("Excellent Only", listOf(FundamentalQualityTier.EXCELLENT)),
    GOOD_ONLY("Good Only", listOf(FundamentalQualityTier.GOOD)),
    ABOVE_AVG_ONLY("Above Average Only", listOf(FundamentalQualityTier.ABOVE_AVERAGE))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FundamentalScoreSectionEditor(
    cfg: ScreenerConditionConfig,
    onUpdate: ((ScreenerConditionConfig) -> ScreenerConditionConfig) -> Unit
) {
    val marketColors = LocalMarketColors.current
    val currentTierSet = cfg.fundamentalTiers.toSet()
    val matchedPreset = FundamentalTierPreset.entries.firstOrNull { it.tiers.toSet() == currentTierSet }
        ?: FundamentalTierPreset.ABOVE_AVG_PLUS
    val growthRules = cfg.fundamentalGrowthRules

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        // Quality Tier compact dropdown + tier match mode
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FormulaTokenText("Quality Tier:")
                CompactDropdownPill(
                    selectedLabel = matchedPreset.label,
                    options = FundamentalTierPreset.entries.map { it to it.label },
                    onSelect = { preset ->
                        onUpdate {
                            it.copy(
                                fundamentalScoreEnabled = true,
                                fundamentalTiers = preset.tiers
                            )
                        }
                    },
                    accent = true,
                    testTag = "fs_tier_dropdown"
                )
            }
        }

        // Quick-add pills for FS Score (0–100), PEG Ratio, and specific Growth % rules
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            val quickAdds = listOf(
                Triple(
                    "+ FS Score",
                    "fs_quick_add_score",
                    FundamentalGrowthConditionRule(
                        id = nextRuleId("fg_fs"),
                        metric = FundamentalGrowthMetric.FS_SCORE,
                        minGrowthPercent = 65.0,
                        enabled = true,
                        operator = RuleComparisonOperator.GREATER_THAN,
                        inclusive = true,
                        ignoreNa = false
                    )
                ),
                Triple(
                    "+ PEG Ratio",
                    "fs_quick_add_peg",
                    FundamentalGrowthConditionRule(
                        id = nextRuleId("fg_peg"),
                        metric = FundamentalGrowthMetric.PEG_RATIO,
                        minGrowthPercent = 1.5,
                        enabled = true,
                        operator = RuleComparisonOperator.LESS_THAN,
                        inclusive = false,
                        ignoreNa = true
                    )
                ),
                Triple(
                    "+ Growth %",
                    "fs_quick_add_growth",
                    FundamentalGrowthConditionRule(
                        id = nextRuleId("fg_gr"),
                        metric = FundamentalGrowthMetric.REVENUE_YOY,
                        minGrowthPercent = 15.0,
                        enabled = true,
                        operator = RuleComparisonOperator.GREATER_THAN,
                        inclusive = false,
                        ignoreNa = false
                    )
                )
            )
            quickAdds.forEach { (label, tag, template) ->
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable {
                            val fresh = template.copy(id = nextRuleId("fg"))
                            onUpdate { c ->
                                c.copy(
                                    fundamentalScoreEnabled = true,
                                    fundamentalGrowthRules = c.fundamentalGrowthRules.appendRuleCapped(fresh)
                                )
                            }
                        }
                        .testTag(tag)
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                        maxLines = 1
                    )
                }
            }
        }

        GroupLogicBar(
            matchMode = cfg.fundamentalGrowthMatchMode,
            minMatchCount = cfg.fundamentalGrowthMinMatchCount,
            conditionCount = growthRules.size,
            onSelectMatchAll = {
                onUpdate { it.copy(fundamentalScoreEnabled = true, fundamentalGrowthMatchMode = ConditionMatchMode.ALL) }
            },
            onSelectMatchAnyN = { n ->
                onUpdate {
                    it.copy(
                        fundamentalScoreEnabled = true,
                        fundamentalGrowthMatchMode = ConditionMatchMode.AT_LEAST_N,
                        fundamentalGrowthMinMatchCount = n.coerceIn(1, growthRules.size.coerceAtLeast(1))
                    )
                }
            },
            onAddRule = {
                val newRule = FundamentalGrowthConditionRule(
                    id = nextRuleId("fg"),
                    metric = FundamentalGrowthMetric.TTM,
                    minGrowthPercent = 10.0,
                    enabled = true,
                    operator = RuleComparisonOperator.GREATER_THAN
                )
                onUpdate { c ->
                    c.copy(
                        fundamentalScoreEnabled = true,
                        fundamentalGrowthRules = c.fundamentalGrowthRules.appendRuleCapped(newRule)
                    )
                }
            },
            testTagPrefix = "fs_group"
        )

        growthRules.forEachIndexed { ruleIndex, rule ->
            key("${ruleIndex}_${rule.id}") {
                val unitSuffix = when (rule.metric) {
                    FundamentalGrowthMetric.FS_SCORE -> ""
                    FundamentalGrowthMetric.PEG_RATIO -> "x"
                    else -> "%"
                }
                val opLabel = when (rule.operator) {
                    RuleComparisonOperator.BETWEEN -> "between"
                    RuleComparisonOperator.LESS_THAN -> if (rule.inclusive) "≤" else "<"
                    RuleComparisonOperator.GREATER_THAN -> if (rule.inclusive) "≥" else ">"
                }
                val skipNote = if (rule.ignoreNa && rule.metric != FundamentalGrowthMetric.FS_SCORE) " • Ignore N/A" else ""
                val summary = when (rule.operator) {
                    RuleComparisonOperator.BETWEEN ->
                        "${rule.metric.shortLabel} between ${formatCompactNumber(rule.minGrowthPercent)}$unitSuffix & ${formatCompactNumber(rule.maxGrowthPercent)}$unitSuffix$skipNote"
                    RuleComparisonOperator.LESS_THAN ->
                        "${rule.metric.shortLabel} $opLabel ${formatCompactNumber(rule.minGrowthPercent)}$unitSuffix$skipNote"
                    RuleComparisonOperator.GREATER_THAN ->
                        "${rule.metric.shortLabel} $opLabel ${formatCompactNumber(rule.minGrowthPercent)}$unitSuffix$skipNote"
                }
                val opChoices = listOf(
                    (RuleComparisonOperator.GREATER_THAN to false) to ">",
                    (RuleComparisonOperator.GREATER_THAN to true) to "≥",
                    (RuleComparisonOperator.LESS_THAN to false) to "<",
                    (RuleComparisonOperator.LESS_THAN to true) to "≤",
                    (RuleComparisonOperator.BETWEEN to false) to "between"
                )
                CompactRuleCard(
                    enabled = rule.enabled,
                    onToggleEnabled = {
                        onUpdate { c ->
                            c.copy(
                                fundamentalScoreEnabled = true,
                                fundamentalGrowthRules = c.fundamentalGrowthRules.updateRuleById(rule.id, { it.id }) {
                                    it.copy(enabled = !it.enabled)
                                }
                            )
                        }
                    },
                    summaryLabel = summary,
                    actions = {
                        RuleRowActions(
                            onDuplicate = {
                                val clone = rule.copy(id = nextRuleId("fg"), enabled = true)
                                onUpdate { c ->
                                    c.copy(
                                        fundamentalScoreEnabled = true,
                                        fundamentalGrowthRules = c.fundamentalGrowthRules.insertRuleAfterId(rule.id, clone) { it.id }
                                    )
                                }
                            },
                            onAddBelow = {
                                val fresh = FundamentalGrowthConditionRule(
                                    id = nextRuleId("fg"),
                                    metric = FundamentalGrowthMetric.YOY,
                                    minGrowthPercent = 15.0,
                                    enabled = true
                                )
                                onUpdate { c ->
                                    c.copy(
                                        fundamentalScoreEnabled = true,
                                        fundamentalGrowthRules = c.fundamentalGrowthRules.insertRuleAfterId(rule.id, fresh) { it.id }
                                    )
                                }
                            },
                            onDelete = {
                                onUpdate { c ->
                                    val remaining = c.fundamentalGrowthRules.filterNot { it.id == rule.id }
                                    c.copy(
                                        fundamentalGrowthRules = remaining,
                                        fundamentalGrowthMinMatchCount = c.fundamentalGrowthMinMatchCount.coerceIn(1, remaining.size.coerceAtLeast(1))
                                    )
                                }
                            },
                            canDelete = growthRules.size > 1,
                            testTagPrefix = "fg_rule_${rule.id}"
                        )
                    },
                    testTag = "fg_rule_card_${rule.id}"
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        CompactDropdownPill(
                            selectedLabel = rule.metric.shortLabel,
                            options = FundamentalGrowthMetric.entries.map { it to "${it.shortLabel} (${it.periodHint})" },
                            onSelect = { metric ->
                                onUpdate { c ->
                                    c.copy(
                                        fundamentalScoreEnabled = true,
                                        fundamentalGrowthRules = c.fundamentalGrowthRules.updateRuleById(rule.id, { it.id }) { old ->
                                            val defaultVal = when (metric) {
                                                FundamentalGrowthMetric.FS_SCORE -> if (old.metric == FundamentalGrowthMetric.FS_SCORE) old.minGrowthPercent else 65.0
                                                FundamentalGrowthMetric.PEG_RATIO -> if (old.metric == FundamentalGrowthMetric.PEG_RATIO) old.minGrowthPercent else 1.5
                                                else -> if (old.metric.isPercent) old.minGrowthPercent else 10.0
                                            }
                                            old.copy(
                                                metric = metric,
                                                minGrowthPercent = defaultVal,
                                                ignoreNa = if (metric == FundamentalGrowthMetric.PEG_RATIO && old.metric != FundamentalGrowthMetric.PEG_RATIO) true else old.ignoreNa,
                                                enabled = true
                                            )
                                        }
                                    )
                                }
                            },
                            accent = true,
                            testTag = "fg_metric_${rule.id}"
                        )
                        CompactDropdownPill(
                            selectedLabel = opLabel,
                            options = opChoices,
                            onSelect = { (op, incl) ->
                                onUpdate { c ->
                                    c.copy(
                                        fundamentalScoreEnabled = true,
                                        fundamentalGrowthRules = c.fundamentalGrowthRules.updateRuleById(rule.id, { it.id }) {
                                            it.copy(operator = op, inclusive = incl, enabled = true)
                                        }
                                    )
                                }
                            },
                            accent = true,
                            testTag = "fg_op_${rule.id}"
                        )
                        CompactNumberBox(
                            value = rule.minGrowthPercent,
                            allowDecimal = rule.metric != FundamentalGrowthMetric.FS_SCORE,
                            allowNegative = rule.metric.isPercent,
                            suffix = unitSuffix,
                            onValueChanged = { v ->
                                val clamped = when (rule.metric) {
                                    FundamentalGrowthMetric.FS_SCORE -> v.coerceIn(0.0, 100.0)
                                    FundamentalGrowthMetric.PEG_RATIO -> v.coerceIn(0.0, 50.0)
                                    else -> v
                                }
                                onUpdate { c ->
                                    c.copy(
                                        fundamentalScoreEnabled = true,
                                        fundamentalGrowthRules = c.fundamentalGrowthRules.updateRuleById(rule.id, { it.id }) {
                                            it.copy(minGrowthPercent = clamped, enabled = true)
                                        }
                                    )
                                }
                            },
                            testTag = "fg_min_${rule.id}"
                        )
                        if (rule.operator == RuleComparisonOperator.BETWEEN) {
                            FormulaTokenText("and")
                            CompactNumberBox(
                                value = rule.maxGrowthPercent,
                                allowDecimal = rule.metric != FundamentalGrowthMetric.FS_SCORE,
                                allowNegative = rule.metric.isPercent,
                                suffix = unitSuffix,
                                onValueChanged = { v ->
                                    val clamped = when (rule.metric) {
                                        FundamentalGrowthMetric.FS_SCORE -> v.coerceIn(0.0, 100.0)
                                        FundamentalGrowthMetric.PEG_RATIO -> v.coerceIn(0.0, 50.0)
                                        else -> v
                                    }
                                    onUpdate { c ->
                                        c.copy(
                                            fundamentalScoreEnabled = true,
                                            fundamentalGrowthRules = c.fundamentalGrowthRules.updateRuleById(rule.id, { it.id }) {
                                                it.copy(maxGrowthPercent = clamped, enabled = true)
                                            }
                                        )
                                    }
                                },
                                testTag = "fg_max_${rule.id}"
                            )
                        }
                        if (rule.metric != FundamentalGrowthMetric.FS_SCORE) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = if (rule.ignoreNa) {
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                                },
                                border = BorderStroke(
                                    1.dp,
                                    if (rule.ignoreNa) MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)
                                    else marketColors.cardBorder
                                ),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable {
                                        onUpdate { c ->
                                            c.copy(
                                                fundamentalScoreEnabled = true,
                                                fundamentalGrowthRules = c.fundamentalGrowthRules.updateRuleById(rule.id, { it.id }) {
                                                    it.copy(ignoreNa = !it.ignoreNa, enabled = true)
                                                }
                                            )
                                        }
                                    }
                                    .testTag("fg_ignore_na_${rule.id}")
                            ) {
                                Text(
                                    text = if (rule.ignoreNa) "Ignore N/A ✓" else "Ignore N/A",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 10.sp,
                                        fontWeight = if (rule.ignoreNa) FontWeight.Bold else FontWeight.Medium
                                    ),
                                    color = if (rule.ignoreNa) MaterialTheme.colorScheme.primary else marketColors.subtleText,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        }

        Text(
            text = "Uses genuine company financials (Sales, Profit, EPS, EBITDA). Missing (N/A) sub-metrics like Op. Profit are skipped and excluded from FS penalty—never treated as 0%.",
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
            color = marketColors.subtleText
        )
    }
}

// =========================================================================================
// 5 & 6. 52-WEEK HIGH / LOW EDITOR: [Timeframe] Down 52W H / Up 52W L [> / < / between] [x]%
// =========================================================================================
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Week52SectionEditor(
    isDownFromHigh: Boolean,
    cfg: ScreenerConditionConfig,
    onUpdate: ((ScreenerConditionConfig) -> ScreenerConditionConfig) -> Unit
) {
    val rules = if (isDownFromHigh) {
        cfg.downFrom52WHighRules.ifEmpty { defaultDown52WHighRules() }
    } else {
        cfg.upFrom52WLowRules.ifEmpty { defaultUp52WLowRules() }
    }
    val matchMode = if (isDownFromHigh) cfg.downFrom52WHighMatchMode else cfg.upFrom52WLowMatchMode
    val minMatchCount = if (isDownFromHigh) cfg.downFrom52WHighMinMatchCount else cfg.upFrom52WLowMinMatchCount
    val metricLabel = if (isDownFromHigh) "Down 52W High" else "Up 52W Low"
    val prefix = if (isDownFromHigh) "h52" else "l52"
    val defaultPct = if (isDownFromHigh) 5.0 else 15.0

    fun mutateRules(
        enableWhenEmpty: Boolean = true,
        transform: (List<Week52ConditionRule>) -> List<Week52ConditionRule>
    ) {
        onUpdate { c ->
            val current = if (isDownFromHigh) {
                c.downFrom52WHighRules.ifEmpty { defaultDown52WHighRules() }
            } else {
                c.upFrom52WLowRules.ifEmpty { defaultUp52WLowRules() }
            }
            val next = transform(current)
            val nextEnabled = if (enableWhenEmpty) true else next.isNotEmpty()
            val safeNext = next.ifEmpty {
                if (isDownFromHigh) defaultDown52WHighRules() else defaultUp52WLowRules()
            }
            if (isDownFromHigh) {
                c.copy(
                    downFrom52WHighEnabled = nextEnabled,
                    downFrom52WHighRules = safeNext,
                    downFrom52WHighMinMatchCount = c.downFrom52WHighMinMatchCount.coerceIn(1, safeNext.size.coerceAtLeast(1)),
                    downFrom52WHighTimeframe = safeNext.firstOrNull()?.timeframe ?: c.downFrom52WHighTimeframe
                )
            } else {
                c.copy(
                    upFrom52WLowEnabled = nextEnabled,
                    upFrom52WLowRules = safeNext,
                    upFrom52WLowMinMatchCount = c.upFrom52WLowMinMatchCount.coerceIn(1, safeNext.size.coerceAtLeast(1)),
                    upFrom52WLowTimeframe = safeNext.firstOrNull()?.timeframe ?: c.upFrom52WLowTimeframe
                )
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        GroupLogicBar(
            matchMode = matchMode,
            minMatchCount = minMatchCount,
            conditionCount = rules.size,
            onSelectMatchAll = {
                onUpdate { c ->
                    if (isDownFromHigh) {
                        c.copy(downFrom52WHighEnabled = true, downFrom52WHighMatchMode = ConditionMatchMode.ALL)
                    } else {
                        c.copy(upFrom52WLowEnabled = true, upFrom52WLowMatchMode = ConditionMatchMode.ALL)
                    }
                }
            },
            onSelectMatchAnyN = { n ->
                onUpdate { c ->
                    val clamped = n.coerceIn(1, rules.size.coerceAtLeast(1))
                    if (isDownFromHigh) {
                        c.copy(
                            downFrom52WHighEnabled = true,
                            downFrom52WHighMatchMode = ConditionMatchMode.AT_LEAST_N,
                            downFrom52WHighMinMatchCount = clamped
                        )
                    } else {
                        c.copy(
                            upFrom52WLowEnabled = true,
                            upFrom52WLowMatchMode = ConditionMatchMode.AT_LEAST_N,
                            upFrom52WLowMinMatchCount = clamped
                        )
                    }
                }
            },
            onAddRule = {
                val fresh = Week52ConditionRule(
                    id = nextRuleId(prefix),
                    timeframe = ChartTimeframe.D1,
                    operator = RuleComparisonOperator.GREATER_THAN,
                    thresholdPercent = defaultPct,
                    maxThresholdPercent = defaultPct * 4.0
                )
                mutateRules { it.appendRuleCapped(fresh) }
            },
            testTagPrefix = "${prefix}_group"
        )

        rules.forEachIndexed { ruleIndex, rule ->
            key("${ruleIndex}_${rule.id}") {
                val summary = when (rule.operator) {
                    RuleComparisonOperator.BETWEEN ->
                        "${rule.timeframe.compactLabel()} $metricLabel ${formatCompactNumber(rule.thresholdPercent)}%–${formatCompactNumber(rule.maxThresholdPercent)}%"
                    RuleComparisonOperator.LESS_THAN ->
                        "${rule.timeframe.compactLabel()} $metricLabel < ${formatCompactNumber(rule.thresholdPercent)}%"
                    RuleComparisonOperator.GREATER_THAN ->
                        "${rule.timeframe.compactLabel()} $metricLabel > ${formatCompactNumber(rule.thresholdPercent)}%"
                }
                CompactRuleCard(
                    enabled = rule.enabled,
                    onToggleEnabled = {
                        mutateRules { live -> live.updateRuleById(rule.id, { it.id }) { it.copy(enabled = !it.enabled) } }
                    },
                    summaryLabel = summary,
                    actions = {
                        RuleRowActions(
                            onDuplicate = {
                                val clone = rule.copy(id = nextRuleId(prefix))
                                mutateRules { live -> live.insertRuleAfterId(rule.id, clone) { it.id } }
                            },
                            onAddBelow = {
                                val fresh = Week52ConditionRule(
                                    id = nextRuleId(prefix),
                                    timeframe = rule.timeframe,
                                    operator = RuleComparisonOperator.GREATER_THAN,
                                    thresholdPercent = defaultPct,
                                    maxThresholdPercent = defaultPct * 4.0
                                )
                                mutateRules { live -> live.insertRuleAfterId(rule.id, fresh) { it.id } }
                            },
                            onDelete = {
                                mutateRules(enableWhenEmpty = false) { live -> live.filterNot { it.id == rule.id } }
                            },
                            canDelete = rules.size > 1,
                            testTagPrefix = "${prefix}_rule_${rule.id}"
                        )
                    },
                    testTag = "${prefix}_rule_card_${rule.id}"
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        CompactDropdownPill(
                            selectedLabel = rule.timeframe.compactLabel(),
                            options = compactRuleTimeframes.map { it to it.compactLabel() },
                            onSelect = { tf ->
                                mutateRules { live -> live.updateRuleById(rule.id, { it.id }) { it.copy(timeframe = tf) } }
                            },
                            accent = true,
                            testTag = "${prefix}_tf_${rule.id}"
                        )
                        FormulaTokenText(metricLabel)
                        CompactDropdownPill(
                            selectedLabel = rule.operator.symbol,
                            options = listOf(
                                RuleComparisonOperator.GREATER_THAN to ">",
                                RuleComparisonOperator.LESS_THAN to "<",
                                RuleComparisonOperator.BETWEEN to "between"
                            ),
                            onSelect = { op ->
                                mutateRules { live -> live.updateRuleById(rule.id, { it.id }) { it.copy(operator = op) } }
                            },
                            accent = true,
                            testTag = "${prefix}_op_${rule.id}"
                        )
                        CompactNumberBox(
                            value = rule.thresholdPercent,
                            allowDecimal = true,
                            suffix = "%",
                            onValueChanged = { v ->
                                mutateRules { live ->
                                    live.updateRuleById(rule.id, { it.id }) { it.copy(thresholdPercent = v.coerceAtLeast(0.0)) }
                                }
                            },
                            testTag = "${prefix}_min_${rule.id}"
                        )
                        if (rule.operator == RuleComparisonOperator.BETWEEN) {
                            FormulaTokenText("and")
                            CompactNumberBox(
                                value = rule.maxThresholdPercent,
                                allowDecimal = true,
                                suffix = "%",
                                onValueChanged = { v ->
                                    mutateRules { live ->
                                        live.updateRuleById(rule.id, { it.id }) { it.copy(maxThresholdPercent = v.coerceAtLeast(0.0)) }
                                    }
                                },
                                testTag = "${prefix}_max_${rule.id}"
                            )
                        }
                    }
                }
            }
        }
    }
}

// =========================================================================================
// 7. PRICE / MOVING AVERAGE EDITOR: [Timeframe] Close [> / <] ([EMA/SMA] [x]) * [y]
// =========================================================================================
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PriceVsMaSectionEditor(
    cfg: ScreenerConditionConfig,
    onUpdate: ((ScreenerConditionConfig) -> ScreenerConditionConfig) -> Unit
) {
    val rules = cfg.priceVsMaRules.ifEmpty { listOf(PriceVsMaConditionRule(id = "pma_1")) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        GroupLogicBar(
            matchMode = cfg.priceVsMaMatchMode,
            minMatchCount = cfg.priceVsMaMinMatchCount,
            conditionCount = rules.size,
            onSelectMatchAll = {
                onUpdate { it.copy(priceVsMaEnabled = true, priceVsMaMatchMode = ConditionMatchMode.ALL) }
            },
            onSelectMatchAnyN = { n ->
                onUpdate {
                    it.copy(
                        priceVsMaEnabled = true,
                        priceVsMaMatchMode = ConditionMatchMode.AT_LEAST_N,
                        priceVsMaMinMatchCount = n.coerceIn(1, rules.size.coerceAtLeast(1))
                    )
                }
            },
            onAddRule = {
                val newRule = PriceVsMaConditionRule(
                    id = nextRuleId("pma"),
                    timeframe = ChartTimeframe.D1,
                    maType = MovingAverageType.EMA,
                    period = 20,
                    leftOperand = PriceMaOperand.CURRENT_CLOSE,
                    rightOperand = PriceMaOperand.CURRENT_MA,
                    operator = RuleComparisonOperator.GREATER_THAN,
                    multiplier = 1.0
                )
                onUpdate { c ->
                    c.copy(priceVsMaEnabled = true, priceVsMaRules = c.priceVsMaRules.appendRuleCapped(newRule))
                }
            },
            testTagPrefix = "pma_group"
        )

        val marketColors = LocalMarketColors.current
        val activeTimeframe = rules.firstOrNull { it.enabled }?.timeframe
            ?: rules.firstOrNull()?.timeframe
            ?: ChartTimeframe.D1
        val emaQuickPeriods = remember { listOf(5, 10, 20, 30, 50, 100, 150, 200) }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Quick Presets:",
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                fontWeight = FontWeight.SemiBold,
                color = marketColors.subtleText,
                maxLines = 1,
                softWrap = false
            )
            emaQuickPeriods.forEach { period ->
                Surface(
                    shape = RoundedCornerShape(7.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                    onClick = {
                        val newRule = PriceVsMaConditionRule(
                            id = nextRuleId("pma"),
                            timeframe = activeTimeframe,
                            maType = MovingAverageType.EMA,
                            period = period,
                            leftOperand = PriceMaOperand.CURRENT_CLOSE,
                            rightOperand = PriceMaOperand.CURRENT_MA,
                            operator = RuleComparisonOperator.GREATER_THAN,
                            comparisonOp = PriceMaComparisonOperator.GT,
                            multiplier = 1.0
                        )
                        onUpdate { c ->
                            c.copy(
                                priceVsMaEnabled = true,
                                priceVsMaRules = c.priceVsMaRules.appendRuleCapped(newRule)
                            )
                        }
                    },
                    modifier = Modifier
                        .height(26.dp)
                        .testTag("pma_ema_preset_$period")
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.padding(horizontal = 8.dp)
                    ) {
                        Text(
                            text = "EMA $period",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }

        rules.forEachIndexed { ruleIndex, rule ->
            key("${ruleIndex}_${rule.id}") {
                val effOp = rule.effectiveComparisonOp()
                val opSym = effOp.symbol
                val multSuffix = if (kotlin.math.abs(rule.multiplier - 1.0) > 1e-6) {
                    " * ${formatCompactNumber(rule.multiplier)}"
                } else {
                    ""
                }
                val summary = "${rule.timeframe.compactLabel()} ${rule.leftOperand.displayLabel(rule.maType, rule.period)} $opSym (${rule.rightOperand.displayLabel(rule.maType, rule.period)})$multSuffix"

                CompactRuleCard(
                    enabled = rule.enabled,
                    onToggleEnabled = {
                        onUpdate { c ->
                            c.copy(
                                priceVsMaEnabled = true,
                                priceVsMaRules = c.priceVsMaRules.updateRuleById(rule.id, { it.id }) {
                                    it.copy(enabled = !it.enabled)
                                }
                            )
                        }
                    },
                    summaryLabel = summary,
                    actions = {
                        RuleRowActions(
                            onDuplicate = {
                                val clone = rule.copy(id = nextRuleId("pma"))
                                onUpdate { c ->
                                    c.copy(
                                        priceVsMaEnabled = true,
                                        priceVsMaRules = c.priceVsMaRules.insertRuleAfterId(rule.id, clone) { it.id }
                                    )
                                }
                            },
                            onAddBelow = {
                                val fresh = PriceVsMaConditionRule(
                                    id = nextRuleId("pma"),
                                    timeframe = rule.timeframe,
                                    maType = rule.maType,
                                    period = rule.period,
                                    leftOperand = PriceMaOperand.CURRENT_CLOSE,
                                    rightOperand = PriceMaOperand.CURRENT_MA,
                                    operator = RuleComparisonOperator.GREATER_THAN,
                                    multiplier = 1.0
                                )
                                onUpdate { c ->
                                    c.copy(
                                        priceVsMaEnabled = true,
                                        priceVsMaRules = c.priceVsMaRules.insertRuleAfterId(rule.id, fresh) { it.id }
                                    )
                                }
                            },
                            onDelete = {
                                onUpdate { c ->
                                    val remaining = c.priceVsMaRules.filterNot { it.id == rule.id }
                                    val nextRules = remaining.ifEmpty {
                                        listOf(PriceVsMaConditionRule(id = "pma_1"))
                                    }
                                    c.copy(
                                        priceVsMaEnabled = remaining.isNotEmpty(),
                                        priceVsMaRules = nextRules,
                                        priceVsMaMinMatchCount = c.priceVsMaMinMatchCount.coerceIn(1, nextRules.size.coerceAtLeast(1))
                                    )
                                }
                            },
                            canDelete = rules.size > 1,
                            testTagPrefix = "pma_rule_${rule.id}"
                        )
                    },
                    testTag = "pma_rule_card_${rule.id}"
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        CompactDropdownPill(
                            selectedLabel = rule.timeframe.compactLabel(),
                            options = compactRuleTimeframes.map { it to it.compactLabel() },
                            onSelect = { tf ->
                                onUpdate { c ->
                                    c.copy(
                                        priceVsMaEnabled = true,
                                        priceVsMaRules = c.priceVsMaRules.updateRuleById(rule.id, { it.id }) {
                                            it.copy(timeframe = tf)
                                        }
                                    )
                                }
                            },
                            accent = true,
                            testTag = "pma_tf_${rule.id}"
                        )
                        CompactDropdownPill(
                            selectedLabel = rule.leftOperand.shortLabel,
                            options = PriceMaOperand.entries.map { it to it.shortLabel },
                            onSelect = { leftOp ->
                                onUpdate { c ->
                                    c.copy(
                                        priceVsMaEnabled = true,
                                        priceVsMaRules = c.priceVsMaRules.updateRuleById(rule.id, { it.id }) {
                                            it.copy(leftOperand = leftOp)
                                        }
                                    )
                                }
                            },
                            testTag = "pma_left_${rule.id}"
                        )
                        CompactDropdownPill(
                            selectedLabel = effOp.label,
                            options = PriceMaComparisonOperator.entries.map { it to it.label },
                            onSelect = { op ->
                                onUpdate { c ->
                                    c.copy(
                                        priceVsMaEnabled = true,
                                        priceVsMaRules = c.priceVsMaRules.updateRuleById(rule.id, { it.id }) {
                                            val legacyOp = when (op) {
                                                PriceMaComparisonOperator.LT, PriceMaComparisonOperator.LTE ->
                                                    RuleComparisonOperator.LESS_THAN
                                                PriceMaComparisonOperator.GT, PriceMaComparisonOperator.GTE, PriceMaComparisonOperator.EQ ->
                                                    RuleComparisonOperator.GREATER_THAN
                                            }
                                            it.copy(operator = legacyOp, comparisonOp = op)
                                        }
                                    )
                                }
                            },
                            accent = true,
                            testTag = "pma_op_${rule.id}"
                        )
                        CompactDropdownPill(
                            selectedLabel = rule.rightOperand.shortLabel,
                            options = PriceMaOperand.entries.map { it to it.shortLabel },
                            onSelect = { rightOp ->
                                onUpdate { c ->
                                    c.copy(
                                        priceVsMaEnabled = true,
                                        priceVsMaRules = c.priceVsMaRules.updateRuleById(rule.id, { it.id }) {
                                            it.copy(rightOperand = rightOp)
                                        }
                                    )
                                }
                            },
                            testTag = "pma_right_${rule.id}"
                        )
                        FormulaTokenText("(")
                        CompactDropdownPill(
                            selectedLabel = rule.maType.label,
                            options = MovingAverageType.entries.map { it to it.label },
                            onSelect = { ma ->
                                onUpdate { c ->
                                    c.copy(
                                        priceVsMaEnabled = true,
                                        priceVsMaRules = c.priceVsMaRules.updateRuleById(rule.id, { it.id }) {
                                            it.copy(maType = ma)
                                        }
                                    )
                                }
                            },
                            testTag = "pma_type_${rule.id}"
                        )
                        CompactIntBox(
                            value = rule.period,
                            minValue = 1,
                            maxValue = 500,
                            onValueChanged = { p ->
                                onUpdate { c ->
                                    c.copy(
                                        priceVsMaEnabled = true,
                                        priceVsMaRules = c.priceVsMaRules.updateRuleById(rule.id, { it.id }) {
                                            it.copy(period = p)
                                        }
                                    )
                                }
                            },
                            testTag = "pma_period_${rule.id}"
                        )
                        FormulaTokenText(") *")
                        CompactNumberBox(
                            value = rule.multiplier,
                            allowDecimal = true,
                            minWidth = 42.dp,
                            maxWidth = 64.dp,
                            onValueChanged = { m ->
                                onUpdate { c ->
                                    c.copy(
                                        priceVsMaEnabled = true,
                                        priceVsMaRules = c.priceVsMaRules.updateRuleById(rule.id, { it.id }) {
                                            it.copy(multiplier = m.coerceAtLeast(0.01))
                                        }
                                    )
                                }
                            },
                            testTag = "pma_mult_${rule.id}"
                        )
                    }
                }
            }
        }
    }
}

// =========================================================================================
// 8. EMA / SMA CROSSOVER EDITOR: [Timeframe] ([EMA/SMA] [x]) [> / <] ([EMA/SMA] [y])
// =========================================================================================
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MaCrossSectionEditor(
    cfg: ScreenerConditionConfig,
    onUpdate: ((ScreenerConditionConfig) -> ScreenerConditionConfig) -> Unit
) {
    val rules = cfg.maCrossRules.ifEmpty {
        listOf(
            MaCrossConditionRule(
                id = "mac_1",
                leftMaType = MovingAverageType.EMA,
                leftPeriod = 5,
                rightMaType = MovingAverageType.EMA,
                rightPeriod = 10
            )
        )
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        // Candle completion compact toggle (applies to all rules in #10)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CompactTogglePill(
                label = "Completed Candle (Close)",
                selected = !cfg.maCrossIncludeIncomplete,
                onClick = { onUpdate { it.copy(maCrossIncludeIncomplete = false) } },
                testTag = "ma_cross_completed_only"
            )
            CompactTogglePill(
                label = "Live Candle (LTP)",
                selected = cfg.maCrossIncludeIncomplete,
                onClick = { onUpdate { it.copy(maCrossIncludeIncomplete = true) } },
                testTag = "ma_cross_include_incomplete"
            )
        }

        // Quick Multi-TF selector row (5m, 15m, 30m, 1h, Daily)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            listOf(
                ChartTimeframe.M5 to "5m",
                ChartTimeframe.M15 to "15m",
                ChartTimeframe.M30 to "30m",
                ChartTimeframe.H1 to "1h",
                ChartTimeframe.D1 to "Daily"
            ).forEach { (tf, label) ->
                val active = rules.isNotEmpty() && rules.all { it.timeframe == tf }
                CompactTogglePill(
                    label = label,
                    selected = active,
                    onClick = {
                        onUpdate { c ->
                            val live = c.maCrossRules.ifEmpty { rules }
                            c.copy(
                                maCrossEnabled = true,
                                maCrossRules = live.map { it.copy(timeframe = tf) }
                            )
                        }
                    },
                    testTag = "mac_quick_tf_${label.lowercase(Locale.US)}"
                )
            }
        }

        GroupLogicBar(
            matchMode = cfg.maCrossMatchMode,
            minMatchCount = cfg.maCrossMinMatchCount,
            conditionCount = rules.size,
            onSelectMatchAll = {
                onUpdate { it.copy(maCrossEnabled = true, maCrossMatchMode = ConditionMatchMode.ALL) }
            },
            onSelectMatchAnyN = { n ->
                onUpdate {
                    it.copy(
                        maCrossEnabled = true,
                        maCrossMatchMode = ConditionMatchMode.AT_LEAST_N,
                        maCrossMinMatchCount = n.coerceIn(1, rules.size.coerceAtLeast(1))
                    )
                }
            },
            onAddRule = {
                val newRule = MaCrossConditionRule(
                    id = nextRuleId("mac"),
                    timeframe = ChartTimeframe.D1,
                    leftMaType = MovingAverageType.EMA,
                    leftPeriod = 5,
                    operator = RuleComparisonOperator.GREATER_THAN,
                    rightMaType = MovingAverageType.EMA,
                    rightPeriod = 10,
                    enabled = true
                )
                onUpdate { c ->
                    c.copy(maCrossEnabled = true, maCrossRules = c.maCrossRules.appendRuleCapped(newRule))
                }
            },
            testTagPrefix = "mac_group"
        )

        rules.forEachIndexed { ruleIndex, rule ->
            key("${ruleIndex}_${rule.id}") {
                // Convert any legacy rule smoothly into editable dynamic fields
                val leftType = if (rule.isDynamicFormula()) rule.leftMaType else rule.maType
                val leftP = rule.leftPeriod ?: rule.pairs.firstOrNull()?.fast?.period ?: 5
                val rightType = if (rule.isDynamicFormula()) rule.rightMaType else rule.maType
                val rightP = rule.rightPeriod ?: rule.pairs.firstOrNull()?.slow?.period ?: 10
                val opSym = if (rule.operator == RuleComparisonOperator.LESS_THAN) "<" else ">"
                val summary = "${rule.timeframe.compactLabel()} (${leftType.label} $leftP) $opSym (${rightType.label} $rightP)"

                fun updateRule(transform: (MaCrossConditionRule) -> MaCrossConditionRule) {
                    onUpdate { c ->
                        c.copy(
                            maCrossEnabled = true,
                            maCrossRules = c.maCrossRules.updateRuleById(rule.id, { it.id }) { currentRule ->
                                val curLeftType = if (currentRule.isDynamicFormula()) currentRule.leftMaType else currentRule.maType
                                val curLeftP = currentRule.leftPeriod ?: currentRule.pairs.firstOrNull()?.fast?.period ?: 5
                                val curRightType = if (currentRule.isDynamicFormula()) currentRule.rightMaType else currentRule.maType
                                val curRightP = currentRule.rightPeriod ?: currentRule.pairs.firstOrNull()?.slow?.period ?: 10
                                transform(
                                    currentRule.copy(
                                        leftMaType = curLeftType,
                                        leftPeriod = curLeftP,
                                        rightMaType = curRightType,
                                        rightPeriod = curRightP
                                    )
                                )
                            }
                        )
                    }
                }

                CompactRuleCard(
                    enabled = rule.enabled,
                    onToggleEnabled = { updateRule { it.copy(enabled = !it.enabled) } },
                    summaryLabel = summary,
                    actions = {
                        RuleRowActions(
                            onDuplicate = {
                                val clone = rule.copy(
                                    id = nextRuleId("mac"),
                                    leftMaType = leftType,
                                    leftPeriod = leftP,
                                    rightMaType = rightType,
                                    rightPeriod = rightP
                                )
                                onUpdate { c ->
                                    c.copy(
                                        maCrossEnabled = true,
                                        maCrossRules = c.maCrossRules.insertRuleAfterId(rule.id, clone) { it.id }
                                    )
                                }
                            },
                            onAddBelow = {
                                val fresh = MaCrossConditionRule(
                                    id = nextRuleId("mac"),
                                    timeframe = rule.timeframe,
                                    leftMaType = MovingAverageType.EMA,
                                    leftPeriod = 10,
                                    operator = RuleComparisonOperator.GREATER_THAN,
                                    rightMaType = MovingAverageType.EMA,
                                    rightPeriod = 20,
                                    enabled = true
                                )
                                onUpdate { c ->
                                    c.copy(
                                        maCrossEnabled = true,
                                        maCrossRules = c.maCrossRules.insertRuleAfterId(rule.id, fresh) { it.id }
                                    )
                                }
                            },
                            onDelete = {
                                onUpdate { c ->
                                    val remaining = c.maCrossRules.filterNot { it.id == rule.id }
                                    val nextRules = remaining.ifEmpty {
                                        listOf(
                                            MaCrossConditionRule(
                                                id = "mac_1",
                                                leftMaType = MovingAverageType.EMA,
                                                leftPeriod = 5,
                                                rightMaType = MovingAverageType.EMA,
                                                rightPeriod = 10
                                            )
                                        )
                                    }
                                    c.copy(
                                        maCrossEnabled = remaining.isNotEmpty(),
                                        maCrossRules = nextRules,
                                        maCrossMinMatchCount = c.maCrossMinMatchCount.coerceIn(1, nextRules.size.coerceAtLeast(1))
                                    )
                                }
                            },
                            canDelete = rules.size > 1,
                            testTagPrefix = "mac_rule_${rule.id}"
                        )
                    },
                    testTag = "mac_rule_card_${rule.id}"
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        CompactDropdownPill(
                            selectedLabel = rule.timeframe.compactLabel(),
                            options = compactRuleTimeframes.map { it to it.compactLabel() },
                            onSelect = { tf -> updateRule { it.copy(timeframe = tf) } },
                            accent = true,
                            testTag = "mac_tf_${rule.id}"
                        )
                        FormulaTokenText("(")
                        CompactDropdownPill(
                            selectedLabel = leftType.label,
                            options = MovingAverageType.entries.map { it to it.label },
                            onSelect = { ma -> updateRule { it.copy(leftMaType = ma, maType = ma) } },
                            testTag = "mac_left_type_${rule.id}"
                        )
                        CompactIntBox(
                            value = leftP,
                            minValue = 1,
                            maxValue = 500,
                            onValueChanged = { p -> updateRule { it.copy(leftPeriod = p) } },
                            testTag = "mac_left_period_${rule.id}"
                        )
                        FormulaTokenText(")")
                        CompactDropdownPill(
                            selectedLabel = opSym,
                            options = listOf(
                                RuleComparisonOperator.GREATER_THAN to ">",
                                RuleComparisonOperator.LESS_THAN to "<"
                            ),
                            onSelect = { op -> updateRule { it.copy(operator = op) } },
                            accent = true,
                            testTag = "mac_op_${rule.id}"
                        )
                        FormulaTokenText("(")
                        CompactDropdownPill(
                            selectedLabel = rightType.label,
                            options = MovingAverageType.entries.map { it to it.label },
                            onSelect = { ma -> updateRule { it.copy(rightMaType = ma) } },
                            testTag = "mac_right_type_${rule.id}"
                        )
                        CompactIntBox(
                            value = rightP,
                            minValue = 1,
                            maxValue = 500,
                            onValueChanged = { p -> updateRule { it.copy(rightPeriod = p) } },
                            testTag = "mac_right_period_${rule.id}"
                        )
                        FormulaTokenText(")")
                    }
                }
            }
        }
    }
}

// =========================================================================================
// 9. PRICE INDICATORS EDITOR (Multi-TF Chartink-style OHLC/Indicator Builder + Quick Presets)
// =========================================================================================
private data class PriceIndicatorQuickPreset(
    val id: String,
    val label: String,
    val buildRule: (selectedIntradayTf: PriceIndicatorTimeframe) -> PriceIndicatorConditionRule
)

internal data class PriceIndicatorTemplateOption(
    val id: String,
    val label: String,
    val hint: String,
    val normalizedKey: String,
    val buildRule: () -> PriceIndicatorConditionRule
)

private fun normalizeTemplateKey(raw: String): String =
    raw.lowercase(Locale.US).replace(Regex("\\s+"), "")

internal val deduplicatedPriceIndicatorTemplates: List<PriceIndicatorTemplateOption> = listOf(
    PriceIndicatorTemplateOption(
        id = "tpl_c_gt_0h",
        label = "(0) 1D Close > (0) 1D High",
        hint = "Price Indicators • Live breakout above day high",
        normalizedKey = normalizeTemplateKey("(0)1dclose>(0)1dhigh")
    ) {
        PriceIndicatorConditionRule(
            id = nextRuleId("pi"),
            left = PriceIndicatorOperand(source = PriceIndicatorSource.CLOSE, timeframe = PriceIndicatorTimeframe.D1, candleOffset = 0),
            operator = PriceComparisonOperator.GREATER_THAN,
            right = PriceIndicatorOperand(source = PriceIndicatorSource.HIGH, timeframe = PriceIndicatorTimeframe.D1, candleOffset = 0)
        )
    },
    PriceIndicatorTemplateOption(
        id = "tpl_c_gt_m1h",
        label = "(0) 1D Close > (-1) 1D High",
        hint = "Price Indicators • Above previous candle high",
        normalizedKey = normalizeTemplateKey("(0)1dclose>(-1)1dhigh")
    ) {
        PriceIndicatorConditionRule(
            id = nextRuleId("pi"),
            left = PriceIndicatorOperand(source = PriceIndicatorSource.CLOSE, timeframe = PriceIndicatorTimeframe.D1, candleOffset = 0),
            operator = PriceComparisonOperator.GREATER_THAN,
            right = PriceIndicatorOperand(source = PriceIndicatorSource.HIGH, timeframe = PriceIndicatorTimeframe.D1, candleOffset = 1)
        )
    },
    PriceIndicatorTemplateOption(
        id = "tpl_c_gt_m1l",
        label = "(0) 1D Close > (-1) 1D Low",
        hint = "Price Indicators • Above previous candle low",
        normalizedKey = normalizeTemplateKey("(0)1dclose>(-1)1dlow")
    ) {
        PriceIndicatorConditionRule(
            id = nextRuleId("pi"),
            left = PriceIndicatorOperand(source = PriceIndicatorSource.CLOSE, timeframe = PriceIndicatorTimeframe.D1, candleOffset = 0),
            operator = PriceComparisonOperator.GREATER_THAN,
            right = PriceIndicatorOperand(source = PriceIndicatorSource.LOW, timeframe = PriceIndicatorTimeframe.D1, candleOffset = 1)
        )
    },
    PriceIndicatorTemplateOption(
        id = "tpl_c_gt_st",
        label = "(0) 1D Close > (0) 1D Supertrend",
        hint = "Price Indicators • Bullish above Supertrend(10,3)",
        normalizedKey = normalizeTemplateKey("(0)1dclose>(0)1dsupertrend")
    ) {
        PriceIndicatorConditionRule(
            id = nextRuleId("pi"),
            left = PriceIndicatorOperand(source = PriceIndicatorSource.CLOSE, timeframe = PriceIndicatorTimeframe.D1, candleOffset = 0),
            operator = PriceComparisonOperator.GREATER_THAN,
            right = PriceIndicatorOperand(source = PriceIndicatorSource.SUPERTREND, timeframe = PriceIndicatorTimeframe.D1, candleOffset = 0)
        )
    },
    PriceIndicatorTemplateOption(
        id = "tpl_c_gt_vwap",
        label = "(0) 15m Close > (0) 15m VWAP",
        hint = "Price Indicators • 15m Close above session VWAP",
        normalizedKey = normalizeTemplateKey("(0)15mclose>(0)15mvwap")
    ) {
        PriceIndicatorConditionRule(
            id = nextRuleId("pi"),
            left = PriceIndicatorOperand(source = PriceIndicatorSource.CLOSE, timeframe = PriceIndicatorTimeframe.M15, candleOffset = 0),
            operator = PriceComparisonOperator.GREATER_THAN,
            right = PriceIndicatorOperand(source = PriceIndicatorSource.VWAP, timeframe = PriceIndicatorTimeframe.M15, candleOffset = 0)
        )
    },
    PriceIndicatorTemplateOption(
        id = "tpl_c_gt_ema20",
        label = "(0) 1D Close > (0) 1D EMA(20)",
        hint = "Price Indicators • Above 20-period EMA",
        normalizedKey = normalizeTemplateKey("(0)1dclose>(0)1dema20")
    ) {
        PriceIndicatorConditionRule(
            id = nextRuleId("pi"),
            left = PriceIndicatorOperand(source = PriceIndicatorSource.CLOSE, timeframe = PriceIndicatorTimeframe.D1, candleOffset = 0),
            operator = PriceComparisonOperator.GREATER_THAN,
            right = PriceIndicatorOperand(source = PriceIndicatorSource.EMA, timeframe = PriceIndicatorTimeframe.D1, period = 20, candleOffset = 0)
        )
    },
    PriceIndicatorTemplateOption(
        id = "tpl_c_gt_ema50",
        label = "(0) 1D Close > (0) 1D EMA(50)",
        hint = "Price Indicators • Above 50-period EMA",
        normalizedKey = normalizeTemplateKey("(0)1dclose>(0)1dema50")
    ) {
        PriceIndicatorConditionRule(
            id = nextRuleId("pi"),
            left = PriceIndicatorOperand(source = PriceIndicatorSource.CLOSE, timeframe = PriceIndicatorTimeframe.D1, candleOffset = 0),
            operator = PriceComparisonOperator.GREATER_THAN,
            right = PriceIndicatorOperand(source = PriceIndicatorSource.EMA, timeframe = PriceIndicatorTimeframe.D1, period = 50, candleOffset = 0)
        )
    },
    PriceIndicatorTemplateOption(
        id = "tpl_c_gt_sma20",
        label = "(0) 1D Close > (0) 1D SMA(20)",
        hint = "Price Indicators • Above 20-period SMA",
        normalizedKey = normalizeTemplateKey("(0)1dclose>(0)1dsma20")
    ) {
        PriceIndicatorConditionRule(
            id = nextRuleId("pi"),
            left = PriceIndicatorOperand(source = PriceIndicatorSource.CLOSE, timeframe = PriceIndicatorTimeframe.D1, candleOffset = 0),
            operator = PriceComparisonOperator.GREATER_THAN,
            right = PriceIndicatorOperand(source = PriceIndicatorSource.SMA, timeframe = PriceIndicatorTimeframe.D1, period = 20, candleOffset = 0)
        )
    },
    PriceIndicatorTemplateOption(
        id = "tpl_c_gt_sma200",
        label = "(0) 1D Close > (0) 1D SMA(200)",
        hint = "Price Indicators • Above 200-period SMA",
        normalizedKey = normalizeTemplateKey("(0)1dclose>(0)1dsma200")
    ) {
        PriceIndicatorConditionRule(
            id = nextRuleId("pi"),
            left = PriceIndicatorOperand(source = PriceIndicatorSource.CLOSE, timeframe = PriceIndicatorTimeframe.D1, candleOffset = 0),
            operator = PriceComparisonOperator.GREATER_THAN,
            right = PriceIndicatorOperand(source = PriceIndicatorSource.SMA, timeframe = PriceIndicatorTimeframe.D1, period = 200, candleOffset = 0)
        )
    },
    PriceIndicatorTemplateOption(
        id = "tpl_c_x_ema20",
        label = "(0) 1D Close Crosses Above (0) 1D EMA(20)",
        hint = "Price Indicators • Fresh EMA(20) crossover",
        normalizedKey = normalizeTemplateKey("(0)1dclosecrossesabove(0)1dema20")
    ) {
        PriceIndicatorConditionRule(
            id = nextRuleId("pi"),
            left = PriceIndicatorOperand(source = PriceIndicatorSource.CLOSE, timeframe = PriceIndicatorTimeframe.D1, candleOffset = 0),
            operator = PriceComparisonOperator.CROSSES_ABOVE,
            right = PriceIndicatorOperand(source = PriceIndicatorSource.EMA, timeframe = PriceIndicatorTimeframe.D1, period = 20, candleOffset = 0)
        )
    },
    PriceIndicatorTemplateOption(
        id = "tpl_c_x_vwap",
        label = "(0) 15m Close Crosses Above (0) 15m VWAP",
        hint = "Price Indicators • 15m fresh VWAP breakout",
        normalizedKey = normalizeTemplateKey("(0)15mclosecrossesabove(0)15mvwap")
    ) {
        PriceIndicatorConditionRule(
            id = nextRuleId("pi"),
            left = PriceIndicatorOperand(source = PriceIndicatorSource.CLOSE, timeframe = PriceIndicatorTimeframe.M15, candleOffset = 0),
            operator = PriceComparisonOperator.CROSSES_ABOVE,
            right = PriceIndicatorOperand(source = PriceIndicatorSource.VWAP, timeframe = PriceIndicatorTimeframe.M15, candleOffset = 0)
        )
    },
    PriceIndicatorTemplateOption(
        id = "tpl_c_max20_h",
        label = "(0) 1D Close Max (-1) 1D High(20)",
        hint = "Price Indicators • 20-bar breakout high",
        normalizedKey = normalizeTemplateKey("(0)1dclosemax(-1)1dhigh20")
    ) {
        PriceIndicatorConditionRule(
            id = nextRuleId("pi"),
            left = PriceIndicatorOperand(source = PriceIndicatorSource.CLOSE, timeframe = PriceIndicatorTimeframe.D1, candleOffset = 0),
            operator = PriceComparisonOperator.MAX,
            right = PriceIndicatorOperand(source = PriceIndicatorSource.HIGH, timeframe = PriceIndicatorTimeframe.D1, candleOffset = 1, rangeMode = PriceIndicatorRangeMode.MAX_N, rangeLength = 20)
        )
    },
    PriceIndicatorTemplateOption(
        id = "tpl_c_min20_l",
        label = "(0) 1D Close Min (-1) 1D Low(20)",
        hint = "Price Indicators • 20-bar breakdown low",
        normalizedKey = normalizeTemplateKey("(0)1dclosemin(-1)1dlow20")
    ) {
        PriceIndicatorConditionRule(
            id = nextRuleId("pi"),
            left = PriceIndicatorOperand(source = PriceIndicatorSource.CLOSE, timeframe = PriceIndicatorTimeframe.D1, candleOffset = 0),
            operator = PriceComparisonOperator.MIN,
            right = PriceIndicatorOperand(source = PriceIndicatorSource.LOW, timeframe = PriceIndicatorTimeframe.D1, candleOffset = 1, rangeMode = PriceIndicatorRangeMode.MIN_N, rangeLength = 20)
        )
    },
    PriceIndicatorTemplateOption(
        id = "tpl_vol_gt_m1",
        label = "(0) 1D Volume > (-1) 1D Volume",
        hint = "Volume • Expanding vs previous candle",
        normalizedKey = normalizeTemplateKey("(0)1dvolume>(-1)1dvolume")
    ) {
        PriceIndicatorConditionRule(
            id = nextRuleId("pi"),
            left = PriceIndicatorOperand(source = PriceIndicatorSource.VOLUME, timeframe = PriceIndicatorTimeframe.D1, candleOffset = 0),
            operator = PriceComparisonOperator.GREATER_THAN,
            right = PriceIndicatorOperand(source = PriceIndicatorSource.VOLUME, timeframe = PriceIndicatorTimeframe.D1, candleOffset = 1)
        )
    },
    PriceIndicatorTemplateOption(
        id = "tpl_rsi_gt_60",
        label = "(0) 1D RSI(14) > 60",
        hint = "Momentum • Bullish RSI(14) strength",
        normalizedKey = normalizeTemplateKey("(0)1drsi>60")
    ) {
        PriceIndicatorConditionRule(
            id = nextRuleId("pi"),
            left = PriceIndicatorOperand(source = PriceIndicatorSource.RSI, timeframe = PriceIndicatorTimeframe.D1, candleOffset = 0),
            operator = PriceComparisonOperator.GREATER_THAN,
            right = PriceIndicatorOperand(source = PriceIndicatorSource.SINGLE, timeframe = PriceIndicatorTimeframe.D1, candleOffset = 0, constantValue = 60.0)
        )
    },
    PriceIndicatorTemplateOption(
        id = "tpl_ts_gt_65",
        label = "TS > 65",
        hint = "UnifiedScoreEngine • Strong Technical Score",
        normalizedKey = normalizeTemplateKey("score_ts>65")
    ) {
        PriceIndicatorConditionRule(
            id = nextRuleId("pi"),
            left = PriceIndicatorOperand(source = PriceIndicatorSource.SCORE_TS, timeframe = PriceIndicatorTimeframe.D1, candleOffset = 0),
            operator = PriceComparisonOperator.GREATER_THAN,
            right = PriceIndicatorOperand(source = PriceIndicatorSource.SINGLE, timeframe = PriceIndicatorTimeframe.D1, candleOffset = 0, constantValue = 65.0)
        )
    },
    PriceIndicatorTemplateOption(
        id = "tpl_fs_gt_65",
        label = "FS > 65",
        hint = "UnifiedScoreEngine • Strong Fundamental Score",
        normalizedKey = normalizeTemplateKey("score_fs>65")
    ) {
        PriceIndicatorConditionRule(
            id = nextRuleId("pi"),
            left = PriceIndicatorOperand(source = PriceIndicatorSource.SCORE_FS, timeframe = PriceIndicatorTimeframe.D1, candleOffset = 0),
            operator = PriceComparisonOperator.GREATER_THAN,
            right = PriceIndicatorOperand(source = PriceIndicatorSource.SINGLE, timeframe = PriceIndicatorTimeframe.D1, candleOffset = 0, constantValue = 65.0)
        )
    },
    PriceIndicatorTemplateOption(
        id = "tpl_tot_gt_70",
        label = "OSS > 70",
        hint = "UnifiedScoreEngine • High Overall Stock Score",
        normalizedKey = normalizeTemplateKey("score_tot>70")
    ) {
        PriceIndicatorConditionRule(
            id = nextRuleId("pi"),
            left = PriceIndicatorOperand(source = PriceIndicatorSource.SCORE_TOT, timeframe = PriceIndicatorTimeframe.D1, candleOffset = 0),
            operator = PriceComparisonOperator.GREATER_THAN,
            right = PriceIndicatorOperand(source = PriceIndicatorSource.SINGLE, timeframe = PriceIndicatorTimeframe.D1, candleOffset = 0, constantValue = 70.0)
        )
    },
    PriceIndicatorTemplateOption(
        id = "tpl_mvg_gt_65",
        label = "MVG > 65",
        hint = "Master Volume Gainer • Strong Multi-TF Conviction",
        normalizedKey = normalizeTemplateKey("mvg>65")
    ) {
        PriceIndicatorConditionRule(
            id = nextRuleId("pi"),
            left = PriceIndicatorOperand(source = PriceIndicatorSource.MVG_SCORE, timeframe = PriceIndicatorTimeframe.M15, candleOffset = 0),
            operator = PriceComparisonOperator.GREATER_THAN,
            right = PriceIndicatorOperand(source = PriceIndicatorSource.SINGLE, timeframe = PriceIndicatorTimeframe.M15, candleOffset = 0, constantValue = 65.0)
        )
    },
    PriceIndicatorTemplateOption(
        id = "tpl_mvg_strong_buy",
        label = "MVG Strong Buying",
        hint = "Master Volume Gainer • Pressure Status = +2 (Strong Buying)",
        normalizedKey = normalizeTemplateKey("mvg_pressure>=2")
    ) {
        PriceIndicatorConditionRule(
            id = nextRuleId("pi"),
            left = PriceIndicatorOperand(source = PriceIndicatorSource.MVG_PRESSURE, timeframe = PriceIndicatorTimeframe.M15, candleOffset = 0),
            operator = PriceComparisonOperator.GREATER_THAN_OR_EQUAL,
            right = PriceIndicatorOperand(source = PriceIndicatorSource.SINGLE, timeframe = PriceIndicatorTimeframe.M15, candleOffset = 0, constantValue = 2.0)
        )
    }
).distinctBy { it.normalizedKey }

private val priceIndicatorQuickPresets: List<PriceIndicatorQuickPreset> = listOf(
    PriceIndicatorQuickPreset("close_gt_prev_high", "Prev High") { _ ->
        PriceIndicatorConditionRule(
            id = nextRuleId("pi"),
            left = PriceIndicatorOperand(source = PriceIndicatorSource.CLOSE, timeframe = PriceIndicatorTimeframe.D1, candleOffset = 0),
            operator = PriceComparisonOperator.GREATER_THAN,
            right = PriceIndicatorOperand(source = PriceIndicatorSource.HIGH, timeframe = PriceIndicatorTimeframe.D1, candleOffset = 1)
        )
    },
    PriceIndicatorQuickPreset("close_gt_prev_low", "Prev Low") { _ ->
        PriceIndicatorConditionRule(
            id = nextRuleId("pi"),
            left = PriceIndicatorOperand(source = PriceIndicatorSource.CLOSE, timeframe = PriceIndicatorTimeframe.D1, candleOffset = 0),
            operator = PriceComparisonOperator.GREATER_THAN,
            right = PriceIndicatorOperand(source = PriceIndicatorSource.LOW, timeframe = PriceIndicatorTimeframe.D1, candleOffset = 1)
        )
    },
    PriceIndicatorQuickPreset("close_gt_ema20", "EMA(20)") { _ ->
        PriceIndicatorConditionRule(
            id = nextRuleId("pi"),
            left = PriceIndicatorOperand(source = PriceIndicatorSource.CLOSE, timeframe = PriceIndicatorTimeframe.D1, candleOffset = 0),
            operator = PriceComparisonOperator.GREATER_THAN,
            right = PriceIndicatorOperand(source = PriceIndicatorSource.EMA, timeframe = PriceIndicatorTimeframe.D1, period = 20, candleOffset = 0)
        )
    },
    PriceIndicatorQuickPreset("close_gt_sma20", "SMA(20)") { _ ->
        PriceIndicatorConditionRule(
            id = nextRuleId("pi"),
            left = PriceIndicatorOperand(source = PriceIndicatorSource.CLOSE, timeframe = PriceIndicatorTimeframe.D1, candleOffset = 0),
            operator = PriceComparisonOperator.GREATER_THAN,
            right = PriceIndicatorOperand(source = PriceIndicatorSource.SMA, timeframe = PriceIndicatorTimeframe.D1, period = 20, candleOffset = 0)
        )
    },
    PriceIndicatorQuickPreset("close_gt_vwap", "VWAP") { intradayTf ->
        PriceIndicatorConditionRule(
            id = nextRuleId("pi"),
            left = PriceIndicatorOperand(source = PriceIndicatorSource.CLOSE, timeframe = intradayTf, candleOffset = 0),
            operator = PriceComparisonOperator.GREATER_THAN,
            right = PriceIndicatorOperand(source = PriceIndicatorSource.VWAP, timeframe = intradayTf, candleOffset = 0)
        )
    },
    PriceIndicatorQuickPreset("close_gt_supertrend", "Supertrend") { _ ->
        PriceIndicatorConditionRule(
            id = nextRuleId("pi"),
            left = PriceIndicatorOperand(source = PriceIndicatorSource.CLOSE, timeframe = PriceIndicatorTimeframe.D1, candleOffset = 0),
            operator = PriceComparisonOperator.GREATER_THAN,
            right = PriceIndicatorOperand(source = PriceIndicatorSource.SUPERTREND, timeframe = PriceIndicatorTimeframe.D1, candleOffset = 0)
        )
    },
    PriceIndicatorQuickPreset("close_gt_ohlc4", "OHLC/4") { _ ->
        PriceIndicatorConditionRule(
            id = nextRuleId("pi"),
            left = PriceIndicatorOperand(source = PriceIndicatorSource.CLOSE, timeframe = PriceIndicatorTimeframe.D1, candleOffset = 0),
            operator = PriceComparisonOperator.GREATER_THAN,
            right = PriceIndicatorOperand(source = PriceIndicatorSource.OHLC4, timeframe = PriceIndicatorTimeframe.D1, candleOffset = 1)
        )
    },
    PriceIndicatorQuickPreset("close_gt_hlc3", "HLC/3") { _ ->
        PriceIndicatorConditionRule(
            id = nextRuleId("pi"),
            left = PriceIndicatorOperand(source = PriceIndicatorSource.CLOSE, timeframe = PriceIndicatorTimeframe.D1, candleOffset = 0),
            operator = PriceComparisonOperator.GREATER_THAN,
            right = PriceIndicatorOperand(source = PriceIndicatorSource.HLC3, timeframe = PriceIndicatorTimeframe.D1, candleOffset = 1)
        )
    },
    PriceIndicatorQuickPreset("close_gt_hl2", "HL/2") { _ ->
        PriceIndicatorConditionRule(
            id = nextRuleId("pi"),
            left = PriceIndicatorOperand(source = PriceIndicatorSource.CLOSE, timeframe = PriceIndicatorTimeframe.D1, candleOffset = 0),
            operator = PriceComparisonOperator.GREATER_THAN,
            right = PriceIndicatorOperand(source = PriceIndicatorSource.HL2, timeframe = PriceIndicatorTimeframe.D1, candleOffset = 1)
        )
    },
    PriceIndicatorQuickPreset("close_gt_upper_bb", "Upper BB") { _ ->
        PriceIndicatorConditionRule(
            id = nextRuleId("pi"),
            left = PriceIndicatorOperand(source = PriceIndicatorSource.CLOSE, timeframe = PriceIndicatorTimeframe.D1, candleOffset = 0),
            operator = PriceComparisonOperator.GREATER_THAN,
            right = PriceIndicatorOperand(source = PriceIndicatorSource.UPPER_BB, timeframe = PriceIndicatorTimeframe.D1, candleOffset = 0)
        )
    },
    PriceIndicatorQuickPreset("close_gt_middle_bb", "Middle BB") { _ ->
        PriceIndicatorConditionRule(
            id = nextRuleId("pi"),
            left = PriceIndicatorOperand(source = PriceIndicatorSource.CLOSE, timeframe = PriceIndicatorTimeframe.D1, candleOffset = 0),
            operator = PriceComparisonOperator.GREATER_THAN,
            right = PriceIndicatorOperand(source = PriceIndicatorSource.MIDDLE_BB, timeframe = PriceIndicatorTimeframe.D1, candleOffset = 0)
        )
    },
    PriceIndicatorQuickPreset("close_gt_lower_bb", "Lower BB") { _ ->
        PriceIndicatorConditionRule(
            id = nextRuleId("pi"),
            left = PriceIndicatorOperand(source = PriceIndicatorSource.CLOSE, timeframe = PriceIndicatorTimeframe.D1, candleOffset = 0),
            operator = PriceComparisonOperator.GREATER_THAN,
            right = PriceIndicatorOperand(source = PriceIndicatorSource.LOWER_BB, timeframe = PriceIndicatorTimeframe.D1, candleOffset = 0)
        )
    },
    PriceIndicatorQuickPreset("close_gt_tenkan", "Tenkan(9)") { _ ->
        PriceIndicatorConditionRule(
            id = nextRuleId("pi"),
            left = PriceIndicatorOperand(source = PriceIndicatorSource.CLOSE, timeframe = PriceIndicatorTimeframe.D1, candleOffset = 0),
            operator = PriceComparisonOperator.GREATER_THAN,
            right = PriceIndicatorOperand(source = PriceIndicatorSource.ICHIMOKU_TENKAN, timeframe = PriceIndicatorTimeframe.D1, candleOffset = 0)
        )
    },
    PriceIndicatorQuickPreset("close_gt_kijun", "Kijun(26)") { _ ->
        PriceIndicatorConditionRule(
            id = nextRuleId("pi"),
            left = PriceIndicatorOperand(source = PriceIndicatorSource.CLOSE, timeframe = PriceIndicatorTimeframe.D1, candleOffset = 0),
            operator = PriceComparisonOperator.GREATER_THAN,
            right = PriceIndicatorOperand(source = PriceIndicatorSource.ICHIMOKU_BASE_LINE, timeframe = PriceIndicatorTimeframe.D1, candleOffset = 0)
        )
    },
    PriceIndicatorQuickPreset("close_gt_ichimoku", "Ichimoku Cloud") { _ ->
        PriceIndicatorConditionRule(
            id = nextRuleId("pi"),
            left = PriceIndicatorOperand(source = PriceIndicatorSource.CLOSE, timeframe = PriceIndicatorTimeframe.D1, candleOffset = 0),
            operator = PriceComparisonOperator.GREATER_THAN,
            right = PriceIndicatorOperand(source = PriceIndicatorSource.ICHIMOKU_CLOUD_TOP, timeframe = PriceIndicatorTimeframe.D1, candleOffset = 0)
        )
    },
    PriceIndicatorQuickPreset("close_gt_max_5", "Max(5) High") { _ ->
        PriceIndicatorConditionRule(
            id = nextRuleId("pi"),
            left = PriceIndicatorOperand(source = PriceIndicatorSource.CLOSE, timeframe = PriceIndicatorTimeframe.D1, candleOffset = 0),
            operator = PriceComparisonOperator.GREATER_THAN,
            right = PriceIndicatorOperand(source = PriceIndicatorSource.HIGH, timeframe = PriceIndicatorTimeframe.D1, candleOffset = 1, rangeMode = PriceIndicatorRangeMode.MAX_N, rangeLength = 5)
        )
    },
    PriceIndicatorQuickPreset("close_gt_max_10", "Max(10) High") { _ ->
        PriceIndicatorConditionRule(
            id = nextRuleId("pi"),
            left = PriceIndicatorOperand(source = PriceIndicatorSource.CLOSE, timeframe = PriceIndicatorTimeframe.D1, candleOffset = 0),
            operator = PriceComparisonOperator.GREATER_THAN,
            right = PriceIndicatorOperand(source = PriceIndicatorSource.HIGH, timeframe = PriceIndicatorTimeframe.D1, candleOffset = 1, rangeMode = PriceIndicatorRangeMode.MAX_N, rangeLength = 10)
        )
    },
    PriceIndicatorQuickPreset("close_gt_max_n_high", "Max(20) High") { _ ->
        PriceIndicatorConditionRule(
            id = nextRuleId("pi"),
            left = PriceIndicatorOperand(source = PriceIndicatorSource.CLOSE, timeframe = PriceIndicatorTimeframe.D1, candleOffset = 0),
            operator = PriceComparisonOperator.GREATER_THAN,
            right = PriceIndicatorOperand(source = PriceIndicatorSource.HIGH, timeframe = PriceIndicatorTimeframe.D1, candleOffset = 1, rangeMode = PriceIndicatorRangeMode.MAX_N, rangeLength = 20)
        )
    },
    PriceIndicatorQuickPreset("close_gt_max_50", "Max(50) High") { _ ->
        PriceIndicatorConditionRule(
            id = nextRuleId("pi"),
            left = PriceIndicatorOperand(source = PriceIndicatorSource.CLOSE, timeframe = PriceIndicatorTimeframe.D1, candleOffset = 0),
            operator = PriceComparisonOperator.GREATER_THAN,
            right = PriceIndicatorOperand(source = PriceIndicatorSource.HIGH, timeframe = PriceIndicatorTimeframe.D1, candleOffset = 1, rangeMode = PriceIndicatorRangeMode.MAX_N, rangeLength = 50)
        )
    },
    PriceIndicatorQuickPreset("close_gt_max_250", "Max(250) High") { _ ->
        PriceIndicatorConditionRule(
            id = nextRuleId("pi"),
            left = PriceIndicatorOperand(source = PriceIndicatorSource.CLOSE, timeframe = PriceIndicatorTimeframe.D1, candleOffset = 0),
            operator = PriceComparisonOperator.GREATER_THAN,
            right = PriceIndicatorOperand(source = PriceIndicatorSource.HIGH, timeframe = PriceIndicatorTimeframe.D1, candleOffset = 1, rangeMode = PriceIndicatorRangeMode.MAX_N, rangeLength = 250)
        )
    },
    PriceIndicatorQuickPreset("close_lt_min_20", "Min(20) Low") { _ ->
        PriceIndicatorConditionRule(
            id = nextRuleId("pi"),
            left = PriceIndicatorOperand(source = PriceIndicatorSource.CLOSE, timeframe = PriceIndicatorTimeframe.D1, candleOffset = 0),
            operator = PriceComparisonOperator.LESS_THAN,
            right = PriceIndicatorOperand(source = PriceIndicatorSource.LOW, timeframe = PriceIndicatorTimeframe.D1, candleOffset = 1, rangeMode = PriceIndicatorRangeMode.MIN_N, rangeLength = 20)
        )
    }
)

private fun ScreenerConditionConfig.isDefaultUntouchedPriceIndicator(): Boolean {
    if (priceIndicatorRules.isEmpty()) return true
    if (priceIndicatorRules.size != 1) return false
    val only = priceIndicatorRules.first()
    return only.id == "pi_1" &&
        only.left.source == PriceIndicatorSource.CLOSE &&
        only.left.timeframe == PriceIndicatorTimeframe.D1 &&
        only.left.period == 1 &&
        (only.left.effectiveCandleOffset() ?: -1) == 0 &&
        only.operator == PriceComparisonOperator.GREATER_THAN &&
        only.right.source == PriceIndicatorSource.HL2 &&
        only.right.timeframe == PriceIndicatorTimeframe.D1 &&
        only.right.period == 1 &&
        only.right.rangeMode == PriceIndicatorRangeMode.SINGLE &&
        (only.right.effectiveCandleOffset() ?: -1) == 0
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PriceIndicatorsSectionEditor(
    cfg: ScreenerConditionConfig,
    onUpdate: ((ScreenerConditionConfig) -> ScreenerConditionConfig) -> Unit
) {
    val marketColors = LocalMarketColors.current
    val hasPi = cfg.priceIndicatorRules.isNotEmpty()
    val hasPma = cfg.priceVsMaRules.isNotEmpty()
    val hasH52 = cfg.downFrom52WHighRules.isNotEmpty()
    val hasL52 = cfg.upFrom52WLowRules.isNotEmpty()
    val hasDyn = cfg.dynamicIndicatorRules.isNotEmpty()
    val hasOtherSubRules = hasPma || hasH52 || hasL52 || hasDyn
    val showPiBuilder = hasPi || !hasOtherSubRules
    val rules = cfg.priceIndicatorRules.ifEmpty {
        listOf(
            ScreenerMetricCatalog.findByKey("score_mas")!!.buildThresholdRule(id = "pi_1")
        )
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (showPiBuilder) {
            GroupLogicBar(
                matchMode = cfg.priceIndicatorsMatchMode,
                minMatchCount = cfg.priceIndicatorsMinMatchCount,
                conditionCount = rules.size,
                onSelectMatchAll = {
                    onUpdate { it.copy(priceIndicatorsEnabled = true, priceIndicatorsMatchMode = ConditionMatchMode.ALL) }
                },
                onSelectMatchAnyN = { n ->
                    onUpdate {
                        it.copy(
                            priceIndicatorsEnabled = true,
                            priceIndicatorsMatchMode = ConditionMatchMode.AT_LEAST_N,
                            priceIndicatorsMinMatchCount = n.coerceIn(1, rules.size.coerceAtLeast(1))
                        )
                    }
                },
                onAddRule = {
                    val fresh = ScreenerMetricCatalog.findByKey("score_mas")!!.buildThresholdRule(id = nextRuleId("pi"))
                    onUpdate { c ->
                        c.copy(
                            priceIndicatorsEnabled = true,
                            priceIndicatorRules = c.priceIndicatorRules.appendRuleCapped(fresh)
                        )
                    }
                },
                testTagPrefix = "pi_group"
            )

            rules.forEachIndexed { ruleIndex, rule ->
                key("${ruleIndex}_${rule.id}") {
                    val isSimpleThreshold = rule.right.source == PriceIndicatorSource.SINGLE
                    val summary = if (isSimpleThreshold) {
                        val leftLabel = ScreenerMetricCatalog.resolveDisplayLabel(rule.left)
                        "$leftLabel ${rule.operator.symbol} ${rule.right.displayLabel()}"
                    } else {
                        "${rule.left.displayLabel()} ${rule.operator.symbol} ${rule.right.displayLabel()}"
                    }
                    CompactRuleCard(
                        enabled = rule.enabled,
                        onToggleEnabled = {
                            onUpdate { c ->
                                c.copy(
                                    priceIndicatorsEnabled = true,
                                    priceIndicatorRules = c.priceIndicatorRules.updateRuleById(rule.id, { it.id }) {
                                        it.copy(enabled = !it.enabled)
                                    }
                                )
                            }
                        },
                        summaryLabel = summary,
                        actions = {
                            RuleRowActions(
                                onDuplicate = {
                                    val clone = rule.copy(id = nextRuleId("pi"))
                                    onUpdate { c ->
                                        c.copy(
                                            priceIndicatorsEnabled = true,
                                            priceIndicatorRules = c.priceIndicatorRules.insertRuleAfterId(rule.id, clone) { it.id }
                                        )
                                    }
                                },
                                onAddBelow = {
                                    val fresh = ScreenerMetricCatalog.findByKey("score_mas")!!.buildThresholdRule(id = nextRuleId("pi"))
                                    onUpdate { c ->
                                        c.copy(
                                            priceIndicatorsEnabled = true,
                                            priceIndicatorRules = c.priceIndicatorRules.insertRuleAfterId(rule.id, fresh) { it.id }
                                        )
                                    }
                                },
                                onDelete = {
                                    onUpdate { c ->
                                        val remaining = c.priceIndicatorRules.filterNot { it.id == rule.id }
                                        val stillHasOthers = c.priceVsMaRules.isNotEmpty() ||
                                            c.downFrom52WHighRules.isNotEmpty() ||
                                            c.upFrom52WLowRules.isNotEmpty() ||
                                            c.dynamicIndicatorRules.isNotEmpty()
                                        if (remaining.isEmpty() && stillHasOthers) {
                                            c.copy(
                                                priceIndicatorsEnabled = true,
                                                priceIndicatorRules = emptyList(),
                                                priceIndicatorsMinMatchCount = 1
                                            )
                                        } else {
                                            val nextRules = remaining.ifEmpty {
                                                listOf(ScreenerMetricCatalog.findByKey("score_mas")!!.buildThresholdRule(id = "pi_1"))
                                            }
                                            c.copy(
                                                priceIndicatorsEnabled = remaining.isNotEmpty() || stillHasOthers,
                                                priceIndicatorRules = nextRules,
                                                priceIndicatorsMinMatchCount = c.priceIndicatorsMinMatchCount.coerceIn(1, nextRules.size.coerceAtLeast(1))
                                            )
                                        }
                                    }
                                },
                                canDelete = rules.size > 1 || hasOtherSubRules,
                                testTagPrefix = "pi_rule_${rule.id}"
                            )
                        },
                        testTag = "pi_rule_card_${rule.id}"
                    ) {
                        if (isSimpleThreshold) {
                            SimpleMetricThresholdRow(
                                rule = rule,
                                onUpdateRule = { updatedRule ->
                                    onUpdate { c ->
                                        val base = c.priceIndicatorRules.ifEmpty { listOf(rule) }
                                        c.copy(
                                            priceIndicatorsEnabled = true,
                                            priceIndicatorRules = base.updateRuleById(rule.id, { it.id }) { updatedRule }
                                        )
                                    }
                                },
                                testTagPrefix = "pi_simple_${rule.id}"
                            )
                        } else {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                CompactOperandTokenGroup(
                                    operand = rule.left,
                                    isRightOperand = false,
                                    onUpdateOperand = { nextOp ->
                                        onUpdate { c ->
                                            c.copy(
                                                priceIndicatorsEnabled = true,
                                                priceIndicatorRules = c.priceIndicatorRules.updateRuleById(rule.id, { it.id }) {
                                                    it.copy(left = nextOp)
                                                }
                                            )
                                        }
                                    },
                                    testTagPrefix = "pi_l_${rule.id}"
                                )

                                CompactDropdownPill(
                                    selectedLabel = rule.operator.symbol,
                                    options = PriceComparisonOperator.selectableOperators.map { op ->
                                        op to if (op.symbol == op.label) op.label else "${op.symbol} (${op.label})"
                                    },
                                    onSelect = { op ->
                                        onUpdate { c ->
                                            c.copy(
                                                priceIndicatorsEnabled = true,
                                                priceIndicatorRules = c.priceIndicatorRules.updateRuleById(rule.id, { it.id }) {
                                                    val nextRight = when (op) {
                                                        PriceComparisonOperator.MAX -> it.right.copy(
                                                            rangeMode = PriceIndicatorRangeMode.MAX_N,
                                                            rangeLength = it.right.rangeLength.coerceIn(2, 500)
                                                        )
                                                        PriceComparisonOperator.MIN -> it.right.copy(
                                                            rangeMode = PriceIndicatorRangeMode.MIN_N,
                                                            rangeLength = it.right.rangeLength.coerceIn(2, 500)
                                                        )
                                                        else -> it.right
                                                    }
                                                    it.copy(operator = op, right = nextRight)
                                                }
                                            )
                                        }
                                    },
                                    accent = true,
                                    testTag = "pi_op_${rule.id}"
                                )

                                CompactOperandTokenGroup(
                                    operand = rule.right,
                                    isRightOperand = true,
                                    onUpdateOperand = { nextOp ->
                                        onUpdate { c ->
                                            c.copy(
                                                priceIndicatorsEnabled = true,
                                                priceIndicatorRules = c.priceIndicatorRules.updateRuleById(rule.id, { it.id }) {
                                                    it.copy(right = nextOp)
                                                }
                                            )
                                        }
                                    },
                                    testTagPrefix = "pi_r_${rule.id}"
                                )
                            }
                        }
                    }
                }
            }
        }

        if (hasPma) {
            if (showPiBuilder) {
                HorizontalDivider(color = marketColors.cardBorder.copy(alpha = 0.55f), modifier = Modifier.padding(vertical = 2.dp))
            }
            Text(
                text = "Moving Average Rules",
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                fontWeight = FontWeight.Bold,
                color = marketColors.subtleText
            )
            PriceVsMaSectionEditor(cfg = cfg, onUpdate = onUpdate)
        }

        if (hasH52) {
            HorizontalDivider(color = marketColors.cardBorder.copy(alpha = 0.55f), modifier = Modifier.padding(vertical = 2.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Down from 52-Week High (%)",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    fontWeight = FontWeight.Bold,
                    color = marketColors.subtleText
                )
                Text(
                    text = "Remove",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier
                        .clickable {
                            onUpdate { c ->
                                c.copy(downFrom52WHighEnabled = false, downFrom52WHighRules = emptyList())
                            }
                        }
                        .padding(horizontal = 6.dp, vertical = 4.dp)
                )
            }
            Week52SectionEditor(isDownFromHigh = true, cfg = cfg, onUpdate = onUpdate)
        }

        if (hasL52) {
            HorizontalDivider(color = marketColors.cardBorder.copy(alpha = 0.55f), modifier = Modifier.padding(vertical = 2.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Up from 52-Week Low (%)",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    fontWeight = FontWeight.Bold,
                    color = marketColors.subtleText
                )
                Text(
                    text = "Remove",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier
                        .clickable {
                            onUpdate { c ->
                                c.copy(upFrom52WLowEnabled = false, upFrom52WLowRules = emptyList())
                            }
                        }
                        .padding(horizontal = 6.dp, vertical = 4.dp)
                )
            }
            Week52SectionEditor(isDownFromHigh = false, cfg = cfg, onUpdate = onUpdate)
        }

        if (hasDyn) {
            HorizontalDivider(color = marketColors.cardBorder.copy(alpha = 0.55f), modifier = Modifier.padding(vertical = 2.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Dynamic Sub-Rules (RSI, VWAP, Breakout, Dist EMA20)",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    fontWeight = FontWeight.Bold,
                    color = marketColors.subtleText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "Remove",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier
                        .clickable {
                            onUpdate { c ->
                                c.copy(dynamicIndicatorsEnabled = false, dynamicIndicatorRules = emptyList())
                            }
                        }
                        .padding(horizontal = 6.dp, vertical = 4.dp)
                )
            }
            DynamicIndicatorSectionEditor(cfg = cfg, onUpdate = onUpdate)
        }
    }
}

private val simpleThresholdOperators: List<PriceComparisonOperator> = listOf(
    PriceComparisonOperator.GREATER_THAN_OR_EQUAL,
    PriceComparisonOperator.GREATER_THAN,
    PriceComparisonOperator.LESS_THAN_OR_EQUAL,
    PriceComparisonOperator.LESS_THAN,
    PriceComparisonOperator.EQUAL_TO
)

@Composable
private fun SimpleMetricThresholdRow(
    rule: PriceIndicatorConditionRule,
    onUpdateRule: (PriceIndicatorConditionRule) -> Unit,
    testTagPrefix: String
) {
    val marketColors = LocalMarketColors.current
    val allMetrics = remember { ScreenerMetricCatalog.canonicalMetrics }
    val selectedEntry = remember(rule.left) {
        ScreenerMetricCatalog.findForOperand(rule.left)
            ?: ScreenerMetricCatalog.findByKey("score_mas")!!
    }
    var metricMenuExpanded by remember { mutableStateOf(false) }
    var opMenuExpanded by remember { mutableStateOf(false) }
    val currentVal = rule.right.constantValue ?: selectedEntry.defaultThreshold
    var textValue by remember(rule.id, selectedEntry.key) {
        mutableStateOf(formatCompactNumber(currentVal))
    }

    LaunchedEffect(currentVal) {
        val parsed = textValue.toDoubleOrNull()
        if (parsed == null || kotlin.math.abs(parsed - currentVal) > 1e-6) {
            textValue = formatCompactNumber(currentVal)
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // [Metric▾]
        Box {
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.primary,
                onClick = { metricMenuExpanded = true },
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .height(38.dp)
                    .testTag("${testTagPrefix}_metric")
            ) {
                Row(
                    modifier = Modifier.padding(start = 10.dp, end = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = selectedEntry.shortLabel,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimary,
                        maxLines = 1,
                        softWrap = false
                    )
                    Icon(
                        imageVector = Icons.Rounded.ArrowDropDown,
                        contentDescription = "Select metric",
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
            DropdownMenu(
                expanded = metricMenuExpanded,
                onDismissRequest = { metricMenuExpanded = false },
                modifier = Modifier.heightIn(max = 320.dp)
            ) {
                allMetrics.forEach { entry ->
                    DropdownMenuItem(
                        text = {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = entry.label,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = if (entry.key == selectedEntry.key) FontWeight.Bold else FontWeight.Normal,
                                    color = if (entry.key == selectedEntry.key) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                Text(
                                    text = entry.category,
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                                    color = marketColors.subtleText,
                                    modifier = Modifier.padding(start = 10.dp)
                                )
                            }
                        },
                        onClick = {
                            metricMenuExpanded = false
                            textValue = formatCompactNumber(entry.defaultThreshold)
                            onUpdateRule(
                                entry.buildThresholdRule(
                                    id = rule.id,
                                    operator = rule.operator.takeIf { it in simpleThresholdOperators }
                                        ?: entry.defaultOperator,
                                    threshold = entry.defaultThreshold
                                ).copy(enabled = rule.enabled)
                            )
                        }
                    )
                }
            }
        }

        // Reusable [TF▾] dropdown pill when MVG (or legacy VG_MTF) is selected
        if (selectedEntry.source == PriceIndicatorSource.MVG_SCORE ||
            selectedEntry.source == PriceIndicatorSource.MVG_BULLISH ||
            selectedEntry.source == PriceIndicatorSource.MVG_BEARISH ||
            selectedEntry.source == PriceIndicatorSource.MVG_PRESSURE ||
            selectedEntry.source == PriceIndicatorSource.MVG_CONFIDENCE ||
            selectedEntry.source == PriceIndicatorSource.VG_MTF
        ) {
            CompactDropdownPill(
                selectedLabel = rule.left.timeframe.compactLabel(),
                options = com.example.domain.model.UnifiedIndicatorRegistry.VG_SELECTABLE_TIMEFRAMES
                    .map { it to it.compactLabel() },
                onSelect = { tf ->
                    onUpdateRule(
                        rule.copy(
                            left = rule.left.copy(timeframe = tf),
                            right = rule.right.copy(timeframe = tf)
                        )
                    )
                },
                accent = true,
                testTag = "${testTagPrefix}_mvg_tf"
            )
        }

        // [Op▾]
        val opLabel = if (rule.operator in simpleThresholdOperators) rule.operator.symbol else ">="
        Box {
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.secondaryContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
                onClick = { opMenuExpanded = true },
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .height(38.dp)
                    .testTag("${testTagPrefix}_op")
            ) {
                Row(
                    modifier = Modifier.padding(start = 10.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(1.dp)
                ) {
                    Text(
                        text = opLabel,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1
                    )
                    Icon(
                        imageVector = Icons.Rounded.ArrowDropDown,
                        contentDescription = "Select operator",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
            DropdownMenu(
                expanded = opMenuExpanded,
                onDismissRequest = { opMenuExpanded = false }
            ) {
                simpleThresholdOperators.forEach { op ->
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = op.symbol,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (op == rule.operator) FontWeight.Bold else FontWeight.Normal,
                                color = if (op == rule.operator) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                }
                            )
                        },
                        onClick = {
                            opMenuExpanded = false
                            onUpdateRule(rule.copy(operator = op))
                        }
                    )
                }
            }
        }

        // [Value]
        OutlinedTextField(
            value = textValue,
            onValueChange = { raw ->
                val cleaned = raw.filterIndexed { idx, ch ->
                    ch.isDigit() || ch == '.' || (selectedEntry.allowNegative && ch == '-' && idx == 0)
                }
                textValue = cleaned
                cleaned.toDoubleOrNull()?.let { parsed ->
                    val clamped = parsed.coerceIn(selectedEntry.minValue, selectedEntry.maxValue)
                    onUpdateRule(
                        rule.copy(
                            right = rule.right.copy(
                                source = PriceIndicatorSource.SINGLE,
                                constantValue = clamped
                            )
                        )
                    )
                }
            },
            singleLine = true,
            placeholder = {
                Text(
                    text = formatCompactNumber(selectedEntry.defaultThreshold),
                    style = MaterialTheme.typography.labelSmall
                )
            },
            keyboardOptions = KeyboardOptions(
                keyboardType = if (selectedEntry.allowNegative) KeyboardType.Text else KeyboardType.Decimal
            ),
            textStyle = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
            shape = RoundedCornerShape(8.dp),
            modifier = Modifier
                .weight(1f)
                .testTag("${testTagPrefix}_value")
        )
    }
}

private val compactCandleOffsetOptions: List<Pair<Int, String>> = listOf(
    0 to "0 (live)",
    1 to "-1 (prev)",
    2 to "-2",
    3 to "-3",
    4 to "-4",
    5 to "-5",
    10 to "-10",
    20 to "-20",
    26 to "-26"
)

@Composable
private fun CompactOperandTokenGroup(
    operand: PriceIndicatorOperand,
    isRightOperand: Boolean,
    onUpdateOperand: (PriceIndicatorOperand) -> Unit,
    testTagPrefix: String
) {
    val effectiveOffset = (operand.effectiveCandleOffset() ?: 0).coerceAtLeast(0)
    val offsetLabel = if (effectiveOffset == 0) "(0)" else "(-$effectiveOffset)"
    val offsetOptions = remember(effectiveOffset) {
        buildList {
            addAll(compactCandleOffsetOptions)
            if (none { it.first == effectiveOffset }) {
                add(effectiveOffset to "-$effectiveOffset")
            }
        }
    }

    val sourceOptions = remember(isRightOperand) {
        val list = if (isRightOperand) {
            PriceIndicatorSource.rightOperandIndicatorSources + PriceIndicatorSource.rightOperandPriceSources
        } else {
            PriceIndicatorSource.leftOperandSources
        }
        list.distinct().map { src ->
            val desc = if (src.formulaLabel != src.label) "${src.label} — ${src.formulaLabel}" else src.label
            src to desc
        }
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        val supportsTfAndOffset = com.example.domain.model.UnifiedIndicatorRegistry.supportsTimeframeAndOffset(operand.source)
        val isVg = operand.source == PriceIndicatorSource.MVG_SCORE ||
            operand.source == PriceIndicatorSource.MVG_BULLISH ||
            operand.source == PriceIndicatorSource.MVG_BEARISH ||
            operand.source == PriceIndicatorSource.MVG_PRESSURE ||
            operand.source == PriceIndicatorSource.MVG_CONFIDENCE ||
            operand.source == PriceIndicatorSource.VG_MTF
        if (supportsTfAndOffset) {
            // 1. [(n)▾] compact numeric candle offset: (0), (-1), (-2), (-3)...
            CompactDropdownPill(
                selectedLabel = offsetLabel,
                options = offsetOptions,
                onSelect = { n ->
                    onUpdateOperand(operand.copy(candleOffset = n, lookback = PriceIndicatorLookback.CURRENT))
                },
                testTag = "${testTagPrefix}_offset_mode"
            )

            // 2. [TF▾]
            val tfList = if (isVg) {
                com.example.domain.model.UnifiedIndicatorRegistry.VG_SELECTABLE_TIMEFRAMES
            } else {
                PriceIndicatorTimeframe.selectableTimeframes
            }
            CompactDropdownPill(
                selectedLabel = operand.timeframe.compactLabel(),
                options = tfList.map { it to it.compactLabel() },
                onSelect = { tf -> onUpdateOperand(operand.copy(timeframe = tf)) },
                accent = true,
                testTag = "${testTagPrefix}_tf"
            )

            // Optional Rolling Highest/Lowest selector (Single / Max N / Min N) — OHLC & technical series only
            if (!isVg) {
                if (operand.rangeMode != PriceIndicatorRangeMode.SINGLE) {
                    CompactDropdownPill(
                        selectedLabel = operand.rangeMode.shortLabel,
                        options = PriceIndicatorRangeMode.entries.map { it to it.label },
                        onSelect = { mode ->
                            onUpdateOperand(
                                operand.copy(
                                    rangeMode = mode,
                                    rangeLength = operand.rangeLength.coerceIn(2, 500)
                                )
                            )
                        },
                        accent = true,
                        testTag = "${testTagPrefix}_range_mode"
                    )
                    CompactIntBox(
                        value = operand.rangeLength.coerceIn(2, 500),
                        minValue = 2,
                        maxValue = 500,
                        minWidth = 34.dp,
                        onValueChanged = { n -> onUpdateOperand(operand.copy(rangeLength = n)) },
                        testTag = "${testTagPrefix}_range_n"
                    )
                } else {
                    CompactDropdownPill(
                        selectedLabel = "1x",
                        options = listOf(
                            PriceIndicatorRangeMode.SINGLE to "Single Candle",
                            PriceIndicatorRangeMode.MAX_N to "Highest (Max N)",
                            PriceIndicatorRangeMode.MIN_N to "Lowest (Min N)"
                        ),
                        onSelect = { mode ->
                            onUpdateOperand(
                                operand.copy(
                                    rangeMode = mode,
                                    rangeLength = operand.rangeLength.coerceIn(2, 500)
                                )
                            )
                        },
                        testTag = "${testTagPrefix}_range_mode"
                    )
                }
            }
        }

        // 3. [Attr▾]
        val attrLabel = when {
            operand.source.usesPeriod -> {
                "${operand.source.shortBaseName}(${operand.source.effectivePeriod(operand.period)})"
            }
            else -> operand.source.label
        }
        CompactDropdownPill(
            selectedLabel = attrLabel,
            options = sourceOptions,
            onSelect = { src ->
                val nextPeriod = when {
                    src.usesPeriod && operand.period <= 1 -> src.defaultPeriod
                    !src.usesPeriod -> 1
                    else -> operand.period
                }
                val nextConst = if (src == PriceIndicatorSource.SINGLE) operand.constantValue ?: 0.0 else null
                onUpdateOperand(
                    operand.copy(
                        source = src,
                        period = nextPeriod,
                        rangeMode = if (src == PriceIndicatorSource.SINGLE || src.isScoreOrGlobal) {
                            PriceIndicatorRangeMode.SINGLE
                        } else {
                            operand.rangeMode
                        },
                        constantValue = nextConst
                    )
                )
            },
            testTag = "${testTagPrefix}_src"
        )

        // Compact inline period box for any parameterized indicator (SMA, EMA, WMA, VWMA, RSI, ATR, ADX, etc.)
        if (operand.source.usesPeriod) {
            CompactIntBox(
                value = operand.source.effectivePeriod(operand.period),
                minValue = 1,
                maxValue = 500,
                minWidth = 34.dp,
                onValueChanged = { p -> onUpdateOperand(operand.copy(period = p)) },
                testTag = "${testTagPrefix}_p"
            )
        }

        // Compact inline numeric box when Single (value comparison) is selected on RHS
        if (isRightOperand && operand.source == PriceIndicatorSource.SINGLE) {
            CompactNumberBox(
                value = operand.constantValue ?: 0.0,
                allowDecimal = true,
                allowNegative = true,
                minWidth = 42.dp,
                maxWidth = 68.dp,
                onValueChanged = { v -> onUpdateOperand(operand.copy(constantValue = v)) },
                testTag = "${testTagPrefix}_val"
            )
        }
    }
}

internal fun formatCompactVolumeThreshold(value: Double): String {
    if (!value.isFinite() || value <= 0.0) return "0"
    return when {
        value >= 10_000_000.0 -> "${formatCompactNumber(value / 10_000_000.0)}Cr"
        value >= 100_000.0 -> "${formatCompactNumber(value / 100_000.0)}L"
        value >= 1_000.0 -> "${formatCompactNumber(value / 1_000.0)}k"
        else -> formatCompactNumber(value)
    }
}

// =========================================================================================
// 13. VOLUME SMA EDITOR: [Timeframe] Volume SMA([n]) [> / <] [threshold]
// =========================================================================================
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun VolumeSmaSectionEditor(
    cfg: ScreenerConditionConfig,
    onUpdate: ((ScreenerConditionConfig) -> ScreenerConditionConfig) -> Unit,
    allowClearAll: Boolean = false
) {
    val rules = cfg.volumeSmaRules.ifEmpty { defaultVolumeSmaConditionRules() }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        GroupLogicBar(
            matchMode = cfg.volumeSmaMatchMode,
            minMatchCount = cfg.volumeSmaMinMatchCount,
            conditionCount = rules.size,
            onSelectMatchAll = {
                onUpdate { c ->
                    val live = c.volumeSmaRules.ifEmpty { defaultVolumeSmaConditionRules() }
                    c.copy(volumeSmaEnabled = true, volumeSmaRules = live, volumeSmaMatchMode = ConditionMatchMode.ALL)
                }
            },
            onSelectMatchAnyN = { n ->
                onUpdate { c ->
                    val live = c.volumeSmaRules.ifEmpty { defaultVolumeSmaConditionRules() }
                    c.copy(
                        volumeSmaEnabled = true,
                        volumeSmaRules = live,
                        volumeSmaMatchMode = ConditionMatchMode.AT_LEAST_N,
                        volumeSmaMinMatchCount = n.coerceIn(1, live.size.coerceAtLeast(1))
                    )
                }
            },
            onAddRule = {
                val newRule = VolumeSmaConditionRule(
                    id = nextRuleId("vol_sma"),
                    timeframe = ChartTimeframe.D1,
                    smaPeriod = 20,
                    operator = RuleComparisonOperator.GREATER_THAN,
                    thresholdVolume = 50_000.0
                )
                onUpdate { c ->
                    val live = c.volumeSmaRules.ifEmpty { defaultVolumeSmaConditionRules() }
                    c.copy(volumeSmaEnabled = true, volumeSmaRules = live.appendRuleCapped(newRule))
                }
            },
            testTagPrefix = "vol_sma_group"
        )

        rules.forEachIndexed { ruleIndex, rule ->
            key("${ruleIndex}_${rule.id}") {
                val opSym = if (rule.operator == RuleComparisonOperator.LESS_THAN) "<" else ">"
                val summary = "${rule.timeframe.compactLabel()} Vol SMA(${rule.smaPeriod}) $opSym ${formatCompactVolumeThreshold(rule.thresholdVolume)}"
                CompactRuleCard(
                    enabled = rule.enabled,
                    onToggleEnabled = {
                        onUpdate { c ->
                            val live = c.volumeSmaRules.ifEmpty { defaultVolumeSmaConditionRules() }
                            c.copy(
                                volumeSmaEnabled = true,
                                volumeSmaRules = live.updateRuleById(rule.id, { it.id }) { it.copy(enabled = !it.enabled) }
                            )
                        }
                    },
                    summaryLabel = summary,
                    actions = {
                        RuleRowActions(
                            onDuplicate = {
                                val clone = rule.copy(id = nextRuleId("vol_sma"))
                                onUpdate { c ->
                                    val live = c.volumeSmaRules.ifEmpty { defaultVolumeSmaConditionRules() }
                                    c.copy(
                                        volumeSmaEnabled = true,
                                        volumeSmaRules = live.insertRuleAfterId(rule.id, clone) { it.id }
                                    )
                                }
                            },
                            onAddBelow = {
                                val fresh = VolumeSmaConditionRule(
                                    id = nextRuleId("vol_sma"),
                                    timeframe = ChartTimeframe.D1,
                                    smaPeriod = 20,
                                    operator = RuleComparisonOperator.GREATER_THAN,
                                    thresholdVolume = 50_000.0
                                )
                                onUpdate { c ->
                                    val live = c.volumeSmaRules.ifEmpty { defaultVolumeSmaConditionRules() }
                                    c.copy(
                                        volumeSmaEnabled = true,
                                        volumeSmaRules = live.insertRuleAfterId(rule.id, fresh) { it.id }
                                    )
                                }
                            },
                            onDelete = {
                                onUpdate { c ->
                                    val live = c.volumeSmaRules.ifEmpty { defaultVolumeSmaConditionRules() }
                                    val remaining = live.filterNot { it.id == rule.id }
                                    if (remaining.isEmpty() && allowClearAll) {
                                        c.copy(
                                            volumeSmaEnabled = false,
                                            volumeSmaRules = emptyList(),
                                            volumeSmaMinMatchCount = 1
                                        )
                                    } else {
                                        val nextRules = remaining.ifEmpty { defaultVolumeSmaConditionRules() }
                                        c.copy(
                                            volumeSmaEnabled = remaining.isNotEmpty(),
                                            volumeSmaRules = nextRules,
                                            volumeSmaMinMatchCount = c.volumeSmaMinMatchCount.coerceIn(1, nextRules.size.coerceAtLeast(1))
                                        )
                                    }
                                }
                            },
                            canDelete = rules.size > 1 || allowClearAll,
                            testTagPrefix = "vol_sma_rule_${rule.id}"
                        )
                    },
                    testTag = "vol_sma_rule_card_${rule.id}"
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            CompactDropdownPill(
                                selectedLabel = rule.timeframe.compactLabel(),
                                options = compactRuleTimeframes.map { it to it.compactLabel() },
                                onSelect = { tf ->
                                    onUpdate { c ->
                                        val live = c.volumeSmaRules.ifEmpty { defaultVolumeSmaConditionRules() }
                                        c.copy(
                                            volumeSmaEnabled = true,
                                            volumeSmaRules = live.updateRuleById(rule.id, { it.id }) { it.copy(timeframe = tf) }
                                        )
                                    }
                                },
                                accent = true,
                                testTag = "vol_sma_tf_${rule.id}"
                            )
                            FormulaTokenText("Vol SMA(")
                            CompactIntBox(
                                value = rule.smaPeriod,
                                minValue = 1,
                                maxValue = 200,
                                minWidth = 36.dp,
                                onValueChanged = { p ->
                                    onUpdate { c ->
                                        val live = c.volumeSmaRules.ifEmpty { defaultVolumeSmaConditionRules() }
                                        c.copy(
                                            volumeSmaEnabled = true,
                                            volumeSmaRules = live.updateRuleById(rule.id, { it.id }) { it.copy(smaPeriod = p) }
                                        )
                                    }
                                },
                                testTag = "vol_sma_period_${rule.id}"
                            )
                            FormulaTokenText(")")
                            CompactDropdownPill(
                                selectedLabel = opSym,
                                options = listOf(
                                    RuleComparisonOperator.GREATER_THAN to ">",
                                    RuleComparisonOperator.LESS_THAN to "<"
                                ),
                                onSelect = { op ->
                                    onUpdate { c ->
                                        val live = c.volumeSmaRules.ifEmpty { defaultVolumeSmaConditionRules() }
                                        c.copy(
                                            volumeSmaEnabled = true,
                                            volumeSmaRules = live.updateRuleById(rule.id, { it.id }) { it.copy(operator = op) }
                                        )
                                    }
                                },
                                accent = true,
                                testTag = "vol_sma_op_${rule.id}"
                            )
                            CompactNumberBox(
                                value = rule.thresholdVolume,
                                allowDecimal = false,
                                minWidth = 64.dp,
                                maxWidth = 96.dp,
                                onValueChanged = { v ->
                                    onUpdate { c ->
                                        val live = c.volumeSmaRules.ifEmpty { defaultVolumeSmaConditionRules() }
                                        c.copy(
                                            volumeSmaEnabled = true,
                                            volumeSmaRules = live.updateRuleById(rule.id, { it.id }) {
                                                it.copy(thresholdVolume = v.coerceAtLeast(0.0))
                                            }
                                        )
                                    }
                                },
                                testTag = "vol_sma_threshold_${rule.id}"
                            )
                        }

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            listOf(
                                25_000.0 to "25k",
                                50_000.0 to "50k",
                                100_000.0 to "1L",
                                500_000.0 to "5L",
                                1_000_000.0 to "10L"
                            ).forEach { (presetVal, label) ->
                                CompactTogglePill(
                                    label = label,
                                    selected = kotlin.math.abs(rule.thresholdVolume - presetVal) < 1.0,
                                    onClick = {
                                        onUpdate { c ->
                                            val live = c.volumeSmaRules.ifEmpty { defaultVolumeSmaConditionRules() }
                                            c.copy(
                                                volumeSmaEnabled = true,
                                                volumeSmaRules = live.updateRuleById(rule.id, { it.id }) {
                                                    it.copy(thresholdVolume = presetVal)
                                                }
                                            )
                                        }
                                    },
                                    testTag = "vol_sma_preset_${label}_${rule.id}"
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

