package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.ConditionMatchMode
import com.example.domain.model.DynamicIndicatorMetric
import com.example.domain.model.DynamicIndicatorRule
import com.example.domain.model.ScreenerConditionConfig
import com.example.domain.model.defaultDynamicIndicatorRules
import com.example.ui.theme.LocalMarketColors
import java.util.Locale
import java.util.UUID
import kotlin.math.abs

private val DYNAMIC_TF_OPTIONS = listOf(
    ChartTimeframe.M5,
    ChartTimeframe.M10,
    ChartTimeframe.M15,
    ChartTimeframe.M30,
    ChartTimeframe.D1
)

private val BREAKOUT_LOOKBACK_OPTIONS = listOf(5, 10, 20, 50)
private val EMA_PERIOD_OPTIONS = listOf(10, 20, 50)
private val CLOSE_NEAR_HIGH_PRESETS = listOf(70.0, 75.0, 80.0, 85.0)

fun formatDynamicIndicatorRuleSummary(rule: DynamicIndicatorRule): String {
    val tf = rule.timeframe.label
    return when (rule.metric) {
        DynamicIndicatorMetric.PREV_DAY_OHLC4 -> "LTP > Prev Day OHLC/4"
        DynamicIndicatorMetric.MAX_DIST_EMA20 -> {
            val maxPct = rule.maxValue ?: if (rule.timeframe.isIntraday) 3.0 else 6.0
            "$tf Dist EMA20 ≤ +${fmtDynNum(maxPct)}%"
        }
        DynamicIndicatorMetric.CHANGE_1D_RANGE -> when {
            rule.minValue != null && rule.maxValue != null ->
                "1D% ${fmtSignedDynNum(rule.minValue)}..${fmtSignedDynNum(rule.maxValue)}%"
            rule.minValue != null -> "1D% ≥ ${fmtSignedDynNum(rule.minValue)}%"
            rule.maxValue != null -> "1D% ≤ ${fmtSignedDynNum(rule.maxValue)}%"
            else -> "1D% Range"
        }
        DynamicIndicatorMetric.RSI_14_RANGE -> when {
            rule.minValue != null && rule.maxValue != null ->
                "$tf RSI(14) ${fmtDynNum(rule.minValue)}–${fmtDynNum(rule.maxValue)}"
            rule.minValue != null -> "$tf RSI(14) ≥ ${fmtDynNum(rule.minValue)}"
            rule.maxValue != null -> "$tf RSI(14) ≤ ${fmtDynNum(rule.maxValue)}"
            else -> "$tf RSI(14)"
        }
        DynamicIndicatorMetric.LTP_ABOVE_VWAP -> "$tf LTP > VWAP"
        DynamicIndicatorMetric.BREAKOUT_N_HIGH -> "$tf LTP > High(${rule.period})"
        DynamicIndicatorMetric.VG_PCT_MIN -> "VG% ≥ ${fmtSignedDynNum(rule.minValue ?: 0.0)}%"
        DynamicIndicatorMetric.TS_MIN -> "$tf TS ≥ ${fmtDynNum(rule.minValue ?: 65.0)}"
        DynamicIndicatorMetric.CLOSE_GT_EMA -> "$tf Close > EMA ${rule.emaPeriod}"
        DynamicIndicatorMetric.EMA_CROSS -> "$tf EMA ${rule.emaPeriod} > EMA ${rule.compareEmaPeriod}"
        DynamicIndicatorMetric.GREEN_CANDLE -> "$tf Green Candle (Close > Open)"
        DynamicIndicatorMetric.CLOSE_NEAR_HIGH -> {
            val pct = (rule.minValue ?: 75.0).coerceIn(1.0, 100.0)
            val topPct = (100.0 - pct).coerceAtLeast(0.0)
            "$tf Close Near High (Top ${fmtDynNum(topPct)}%)"
        }
    }
}

private fun fmtDynNum(v: Double): String =
    if (abs(v - v.toLong().toDouble()) < 1e-6) v.toLong().toString()
    else String.format(Locale.US, "%.1f", v).trimEnd('0').trimEnd('.')

private fun fmtSignedDynNum(v: Double): String =
    if (v > 0.0) "+${fmtDynNum(v)}" else fmtDynNum(v)

/**
 * Editable builder for dynamic setup indicators (Prev Day OHLC/4, Max Distance from EMA 20,
 * Close > EMA N, EMA Fast > EMA Slow, 1D% Change range, RSI(14) range, VWAP, Breakout N-High,
 * VG% >= min%, and TS >= min) evaluated strictly from cached candles & live QuoteHub.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DynamicIndicatorSectionEditor(
    cfg: ScreenerConditionConfig,
    onUpdate: ((ScreenerConditionConfig) -> ScreenerConditionConfig) -> Unit
) {
    val marketColors = LocalMarketColors.current
    val rules = remember(cfg.dynamicIndicatorRules) {
        cfg.dynamicIndicatorRules.ifEmpty { defaultDynamicIndicatorRules() }
    }
    val enabledCount = rules.count { it.enabled }

    fun replaceRule(ruleId: String, transform: (DynamicIndicatorRule) -> DynamicIndicatorRule) {
        onUpdate { current ->
            val next = current.dynamicIndicatorRules.map { r ->
                if (r.id == ruleId) transform(r) else r
            }
            val nextMax = next.count { it.enabled }.coerceAtLeast(1)
            current.copy(
                dynamicIndicatorsEnabled = next.any { it.enabled },
                dynamicIndicatorRules = next,
                dynamicIndicatorsMinMatchCount = current.dynamicIndicatorsMinMatchCount.coerceIn(1, nextMax)
            )
        }
    }

    fun removeRule(ruleId: String) {
        onUpdate { current ->
            val next = current.dynamicIndicatorRules.filterNot { it.id == ruleId }
            val nextMax = next.count { it.enabled }.coerceAtLeast(1)
            current.copy(
                dynamicIndicatorsEnabled = next.any { it.enabled },
                dynamicIndicatorRules = next,
                dynamicIndicatorsMinMatchCount = current.dynamicIndicatorsMinMatchCount.coerceIn(1, nextMax)
            )
        }
    }

    fun addRule(metric: DynamicIndicatorMetric) {
        val newRule = DynamicIndicatorRule(
            id = "dyn_${metric.name.lowercase(Locale.US)}_${UUID.randomUUID().toString().take(6)}",
            metric = metric,
            timeframe = ChartTimeframe.M15,
            enabled = true,
            minValue = when (metric) {
                DynamicIndicatorMetric.CHANGE_1D_RANGE -> 0.5
                DynamicIndicatorMetric.RSI_14_RANGE -> 45.0
                DynamicIndicatorMetric.VG_PCT_MIN -> 25.0
                DynamicIndicatorMetric.TS_MIN -> 65.0
                DynamicIndicatorMetric.CLOSE_NEAR_HIGH -> 75.0
                else -> null
            },
            maxValue = when (metric) {
                DynamicIndicatorMetric.CHANGE_1D_RANGE -> 2.5
                DynamicIndicatorMetric.RSI_14_RANGE -> 60.0
                DynamicIndicatorMetric.MAX_DIST_EMA20 -> 3.0
                else -> null
            },
            period = 20,
            emaPeriod = 10,
            compareEmaPeriod = 20
        )
        onUpdate { current ->
            val next = current.dynamicIndicatorRules + newRule
            current.copy(
                dynamicIndicatorsEnabled = true,
                dynamicIndicatorRules = next
            )
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("dynamic_indicators_editor"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = "Computed from cached candles & live QuoteHub (0 extra network calls). Toggle any rule or guardrail ON/OFF.",
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
            color = marketColors.subtleText
        )

        // Rules list
        rules.forEach { rule ->
            DynamicIndicatorRuleCard(
                rule = rule,
                canDelete = rules.size > 1,
                onUpdateRule = { updated -> replaceRule(rule.id) { updated } },
                onRemove = { removeRule(rule.id) }
            )
        }

        // Quick-add pills for all dynamic indicator metrics
        Text(
            text = "Add Dynamic Rule ($enabledCount active):",
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            DynamicIndicatorMetric.entries.forEach { metric ->
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                    onClick = { addRule(metric) },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("dyn_add_${metric.name.lowercase(Locale.US)}")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = "Add ${metric.shortLabel}",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(13.dp)
                        )
                        Spacer(modifier = Modifier.width(3.dp))
                        Text(
                            text = metric.shortLabel,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DynamicIndicatorRuleCard(
    rule: DynamicIndicatorRule,
    canDelete: Boolean,
    onUpdateRule: (DynamicIndicatorRule) -> Unit,
    onRemove: () -> Unit
) {
    val marketColors = LocalMarketColors.current
    val summary = remember(rule) { rule.label?.takeIf { it.isNotBlank() && it.startsWith("Guardrail:") } ?: formatDynamicIndicatorRuleSummary(rule) }

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (rule.enabled) {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.14f)
        },
        border = BorderStroke(
            width = 1.dp,
            color = if (rule.enabled) MaterialTheme.colorScheme.primary.copy(alpha = 0.45f) else marketColors.cardBorder
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("dyn_rule_card_${rule.id}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = summary,
                        style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.5.sp),
                        fontWeight = FontWeight.Bold,
                        color = if (rule.enabled) MaterialTheme.colorScheme.onSurface else marketColors.subtleText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = rule.metric.label,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                        color = marketColors.subtleText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (canDelete) {
                        IconButton(
                            onClick = onRemove,
                            modifier = Modifier.testTag("dyn_remove_${rule.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Remove rule",
                                tint = marketColors.subtleText,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                    Switch(
                        checked = rule.enabled,
                        onCheckedChange = { checked -> onUpdateRule(rule.copy(enabled = checked)) },
                        modifier = Modifier.testTag("dyn_switch_${rule.id}")
                    )
                }
            }

            // Timeframe selector where applicable
            if (rule.metric.supportsTimeframe) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "TF:",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = marketColors.subtleText
                    )
                    DYNAMIC_TF_OPTIONS.forEach { tf ->
                        val selected = rule.timeframe == tf
                        Surface(
                            shape = RoundedCornerShape(7.dp),
                            color = if (selected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.surface
                            },
                            border = BorderStroke(
                                1.dp,
                                if (selected) MaterialTheme.colorScheme.primary else marketColors.cardBorder
                            ),
                            onClick = {
                                val updated = if (rule.metric == DynamicIndicatorMetric.MAX_DIST_EMA20 &&
                                    (rule.maxValue == null || rule.maxValue == 3.0 || rule.maxValue == 6.0)
                                ) {
                                    rule.copy(
                                        timeframe = tf,
                                        maxValue = if (tf.isIntraday) 3.0 else 6.0
                                    )
                                } else {
                                    rule.copy(timeframe = tf)
                                }
                                onUpdateRule(updated)
                            },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("dyn_tf_${rule.id}_${tf.name.lowercase(Locale.US)}")
                        ) {
                            Text(
                                text = tf.label,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 10.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                ),
                                color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }

            // Metric-specific parameters
            when (rule.metric) {
                DynamicIndicatorMetric.BREAKOUT_N_HIGH -> {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "Lookback N:",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = marketColors.subtleText,
                            modifier = Modifier.align(Alignment.CenterVertically)
                        )
                        BREAKOUT_LOOKBACK_OPTIONS.forEach { n ->
                            val selected = rule.period == n
                            Surface(
                                shape = RoundedCornerShape(7.dp),
                                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                                border = BorderStroke(
                                    1.dp,
                                    if (selected) MaterialTheme.colorScheme.primary else marketColors.cardBorder
                                ),
                                onClick = { onUpdateRule(rule.copy(period = n)) },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("dyn_period_${rule.id}_$n")
                            ) {
                                Text(
                                    text = "$n",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 10.5.sp,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                    ),
                                    color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }

                DynamicIndicatorMetric.CLOSE_GT_EMA -> {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "EMA:",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = marketColors.subtleText,
                            modifier = Modifier.align(Alignment.CenterVertically)
                        )
                        EMA_PERIOD_OPTIONS.forEach { p ->
                            val selected = rule.emaPeriod == p
                            Surface(
                                shape = RoundedCornerShape(7.dp),
                                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                                border = BorderStroke(
                                    1.dp,
                                    if (selected) MaterialTheme.colorScheme.primary else marketColors.cardBorder
                                ),
                                onClick = { onUpdateRule(rule.copy(emaPeriod = p)) },
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Text(
                                    text = "EMA $p",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 10.sp,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                    ),
                                    color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }

                DynamicIndicatorMetric.EMA_CROSS -> {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        DynamicNumericField(
                            label = "Fast EMA",
                            value = rule.emaPeriod.toDouble(),
                            onValueChanged = { v ->
                                if (v != null) onUpdateRule(rule.copy(emaPeriod = v.toInt().coerceIn(2, 200)))
                            },
                            modifier = Modifier.weight(1f),
                            testTag = "dyn_ema_fast_${rule.id}"
                        )
                        DynamicNumericField(
                            label = "Slow EMA",
                            value = rule.compareEmaPeriod.toDouble(),
                            onValueChanged = { v ->
                                if (v != null) onUpdateRule(rule.copy(compareEmaPeriod = v.toInt().coerceIn(2, 200)))
                            },
                            modifier = Modifier.weight(1f),
                            testTag = "dyn_ema_slow_${rule.id}"
                        )
                    }
                }

                DynamicIndicatorMetric.CHANGE_1D_RANGE,
                DynamicIndicatorMetric.RSI_14_RANGE -> {
                    val unit = if (rule.metric == DynamicIndicatorMetric.CHANGE_1D_RANGE) "%" else ""
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        DynamicNumericField(
                            label = "Min$unit",
                            value = rule.minValue,
                            onValueChanged = { v -> onUpdateRule(rule.copy(minValue = v)) },
                            modifier = Modifier.weight(1f),
                            testTag = "dyn_min_${rule.id}"
                        )
                        DynamicNumericField(
                            label = "Max$unit",
                            value = rule.maxValue,
                            onValueChanged = { v -> onUpdateRule(rule.copy(maxValue = v)) },
                            modifier = Modifier.weight(1f),
                            testTag = "dyn_max_${rule.id}"
                        )
                    }
                }

                DynamicIndicatorMetric.MAX_DIST_EMA20 -> {
                    DynamicNumericField(
                        label = "Max % above EMA 20",
                        value = rule.maxValue ?: if (rule.timeframe.isIntraday) 3.0 else 6.0,
                        onValueChanged = { v ->
                            onUpdateRule(rule.copy(maxValue = v?.coerceIn(0.1, 100.0)))
                        },
                        modifier = Modifier.fillMaxWidth(),
                        testTag = "dyn_max_dist_${rule.id}"
                    )
                }

                DynamicIndicatorMetric.VG_PCT_MIN -> {
                    DynamicNumericField(
                        label = "Min VG %",
                        value = rule.minValue ?: 0.0,
                        onValueChanged = { v -> onUpdateRule(rule.copy(minValue = v)) },
                        modifier = Modifier.fillMaxWidth(),
                        testTag = "dyn_vg_min_${rule.id}"
                    )
                }

                DynamicIndicatorMetric.TS_MIN -> {
                    DynamicNumericField(
                        label = "Min TS (0–100)",
                        value = rule.minValue ?: 65.0,
                        onValueChanged = { v ->
                            onUpdateRule(rule.copy(minValue = v?.coerceIn(0.0, 100.0)))
                        },
                        modifier = Modifier.fillMaxWidth(),
                        testTag = "dyn_ts_min_${rule.id}"
                    )
                }

                DynamicIndicatorMetric.CLOSE_NEAR_HIGH -> {
                    val currentPct = (rule.minValue ?: 75.0).coerceIn(1.0, 100.0)
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "Top Range:",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                color = marketColors.subtleText,
                                modifier = Modifier.align(Alignment.CenterVertically)
                            )
                            CLOSE_NEAR_HIGH_PRESETS.forEach { presetPct ->
                                val selected = abs(currentPct - presetPct) < 0.05
                                val topWick = (100.0 - presetPct).toInt()
                                Surface(
                                    shape = RoundedCornerShape(7.dp),
                                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                                    border = BorderStroke(
                                        1.dp,
                                        if (selected) MaterialTheme.colorScheme.primary else marketColors.cardBorder
                                    ),
                                    onClick = { onUpdateRule(rule.copy(minValue = presetPct)) },
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("dyn_cnh_${rule.id}_${presetPct.toInt()}")
                                ) {
                                    Text(
                                        text = "${presetPct.toInt()}% (Top $topWick%)",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = 10.sp,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                        ),
                                        color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }
                        DynamicNumericField(
                            label = "Min Range Position % (75 = Top 25%)",
                            value = rule.minValue ?: 75.0,
                            onValueChanged = { v ->
                                onUpdateRule(rule.copy(minValue = v?.coerceIn(1.0, 100.0)))
                            },
                            modifier = Modifier.fillMaxWidth(),
                            testTag = "dyn_cnh_val_${rule.id}"
                        )
                    }
                }

                DynamicIndicatorMetric.LTP_ABOVE_VWAP -> {
                    if (!rule.timeframe.isIntraday) {
                        Text(
                            text = "Auto-skipped on ${rule.timeframe.label} (BTST mode).",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = marketColors.subtleText
                        )
                    }
                }

                DynamicIndicatorMetric.PREV_DAY_OHLC4,
                DynamicIndicatorMetric.GREEN_CANDLE -> Unit
            }
        }
    }
}

@Composable
private fun DynamicNumericField(
    label: String,
    value: Double?,
    onValueChanged: (Double?) -> Unit,
    modifier: Modifier = Modifier,
    testTag: String
) {
    var text by remember(testTag) {
        mutableStateOf(value?.let(::fmtDynNum).orEmpty())
    }
    LaunchedEffect(value) {
        val current = text.toDoubleOrNull()
        val bothNull = value == null && text.isBlank()
        val close = value != null && current != null && abs(current - value) < 1e-6
        if (!bothNull && !close) {
            text = value?.let(::fmtDynNum).orEmpty()
        }
    }
    OutlinedTextField(
        value = text,
        onValueChange = { raw ->
            val cleaned = raw.filter { it.isDigit() || it == '.' || it == '-' || it == '+' }
            text = cleaned
            if (cleaned.isBlank()) {
                onValueChanged(null)
            } else {
                cleaned.toDoubleOrNull()?.let { parsed ->
                    if (parsed.isFinite()) onValueChanged(parsed)
                }
            }
        },
        label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        singleLine = true,
        placeholder = { Text("Any") },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        textStyle = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
        shape = RoundedCornerShape(8.dp),
        modifier = modifier.testTag(testTag)
    )
}
