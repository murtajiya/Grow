package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.model.FundamentalGrowthConditionRule
import com.example.domain.model.FundamentalGrowthMetric
import com.example.domain.model.defaultFundamentalGrowthRules
import com.example.ui.theme.LocalMarketColors
import java.util.Locale
import kotlin.math.floor
import kotlin.math.roundToInt

private val growthThresholdPresets = listOf(1.0, 2.0, 3.0, 5.0, 10.0, 15.0, 20.0, 30.0)

/**
 * Compact configurable Fundamental Growth condition editor for:
 * - QoQ Growth > X% (Sequential Quarter)
 * - QOQ Growth > X% (Same Quarter YoY)
 * - TTM Growth > X% (Trailing 12 Months YoY)
 * - YoY Growth > X% (Annual FY YoY)
 *
 * Uses synchronous local input state for direct numeric entry so typing thresholds never drops
 * characters, alongside +/- 1% steppers and quick percentage chips (1%, 2%, 3%... and higher).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FundamentalGrowthRulesList(
    rules: List<FundamentalGrowthConditionRule>,
    onToggleRule: (FundamentalGrowthMetric, Boolean) -> Unit,
    onUpdateThreshold: (FundamentalGrowthMetric, Double) -> Unit,
    modifier: Modifier = Modifier
) {
    val marketColors = LocalMarketColors.current
    val normalizedRules = remember(rules) {
        val byMetric = rules.associateBy { it.metric }
        defaultFundamentalGrowthRules().map { defaultRule ->
            byMetric[defaultRule.metric] ?: defaultRule
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        normalizedRules.forEach { rule ->
            FundamentalGrowthRuleItem(
                rule = rule,
                onToggle = { enabled -> onToggleRule(rule.metric, enabled) },
                onThresholdChange = { nextPct -> onUpdateThreshold(rule.metric, nextPct) }
            )
        }

        Text(
            text = "Uses genuine company financials (Sales, Profit, EPS, EBITDA). Unavailable (N/A) data is excluded—never treated as 0%.",
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp, lineHeight = 13.sp),
            color = marketColors.subtleText,
            modifier = Modifier
                .padding(top = 2.dp)
                .testTag("fs_growth_data_honesty_note")
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FundamentalGrowthRuleItem(
    rule: FundamentalGrowthConditionRule,
    onToggle: (Boolean) -> Unit,
    onThresholdChange: (Double) -> Unit
) {
    val marketColors = LocalMarketColors.current
    val focusManager = LocalFocusManager.current
    val metricKey = rule.metric.name.lowercase(Locale.US)

    var textValue by remember(rule.metric) { mutableStateOf(formatGrowthNumber(rule.minGrowthPercent)) }
    var lastCommitted by remember(rule.metric) { mutableStateOf(rule.minGrowthPercent) }

    LaunchedEffect(rule.minGrowthPercent) {
        if (rule.minGrowthPercent != lastCommitted) {
            lastCommitted = rule.minGrowthPercent
            textValue = formatGrowthNumber(rule.minGrowthPercent)
        }
    }

    fun commitThreshold(next: Double) {
        val sanitized = next.coerceIn(0.0, 500.0)
        lastCommitted = sanitized
        textValue = formatGrowthNumber(sanitized)
        onThresholdChange(sanitized)
    }

    Surface(
        shape = RoundedCornerShape(9.dp),
        color = if (rule.enabled) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.32f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f)
        },
        border = BorderStroke(
            width = 1.dp,
            color = if (rule.enabled) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
            } else {
                marketColors.cardBorder
            }
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("fs_growth_row_$metricKey")
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                // Toggle check + label
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .weight(1f)
                        .clickable { onToggle(!rule.enabled) }
                        .testTag("fs_growth_toggle_$metricKey")
                ) {
                    Surface(
                        shape = RoundedCornerShape(5.dp),
                        color = if (rule.enabled) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.surface
                        },
                        border = BorderStroke(
                            1.dp,
                            if (rule.enabled) MaterialTheme.colorScheme.primary else marketColors.cardBorder
                        ),
                        modifier = Modifier.size(18.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            if (rule.enabled) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = "Enabled ${rule.metric.label}",
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(12.dp)
                                )
                            }
                        }
                    }

                    Column {
                        Text(
                            text = "${rule.metric.label} >",
                            style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.5.sp),
                            fontWeight = if (rule.enabled) FontWeight.Bold else FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = rule.metric.periodHint,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                            color = marketColors.subtleText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                // Compact dynamic threshold stepper + direct text input: [-] [ X % ] [+]
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, marketColors.cardBorder),
                        onClick = {
                            val current = textValue.toDoubleOrNull() ?: rule.minGrowthPercent
                            val next = (floor(current) - 1.0).coerceAtLeast(0.0)
                            commitThreshold(next)
                        },
                        modifier = Modifier
                            .size(26.dp)
                            .testTag("fs_growth_dec_$metricKey")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Remove,
                                contentDescription = "Decrease ${rule.metric.shortLabel} threshold",
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(13.dp)
                            )
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(
                            1.dp,
                            if (rule.enabled) MaterialTheme.colorScheme.primary else marketColors.cardBorder
                        ),
                        modifier = Modifier
                            .width(62.dp)
                            .height(26.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                            modifier = Modifier.padding(horizontal = 5.dp)
                        ) {
                            BasicTextField(
                                value = textValue,
                                onValueChange = { raw ->
                                    val filtered = sanitizeDecimalInput(raw)
                                    textValue = filtered
                                    val parsed = filtered.toDoubleOrNull()
                                    if (parsed != null && parsed >= 0.0 && parsed <= 500.0) {
                                        lastCommitted = parsed
                                        onThresholdChange(parsed)
                                    }
                                },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.Decimal,
                                    imeAction = ImeAction.Done
                                ),
                                keyboardActions = KeyboardActions(
                                    onDone = { focusManager.clearFocus() }
                                ),
                                textStyle = MaterialTheme.typography.labelMedium.copy(
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    textAlign = TextAlign.End
                                ),
                                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("fs_growth_input_$metricKey")
                            )
                            Text(
                                text = "%",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, marketColors.cardBorder),
                        onClick = {
                            val current = textValue.toDoubleOrNull() ?: rule.minGrowthPercent
                            val next = (floor(current) + 1.0).coerceAtMost(500.0)
                            commitThreshold(next)
                        },
                        modifier = Modifier
                            .size(26.dp)
                            .testTag("fs_growth_inc_$metricKey")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = "Increase ${rule.metric.shortLabel} threshold",
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(13.dp)
                            )
                        }
                    }
                }
            }

            AnimatedVisibility(visible = rule.enabled) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    growthThresholdPresets.forEach { preset ->
                        val isSelected = kotlin.math.abs(rule.minGrowthPercent - preset) < 0.001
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
                            onClick = { commitThreshold(preset) },
                            modifier = Modifier
                                .height(22.dp)
                                .testTag("fs_growth_preset_${metricKey}_${preset.roundToInt()}")
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(horizontal = 6.dp)
                            ) {
                                Text(
                                    text = ">${preset.roundToInt()}%",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isSelected) {
                                        MaterialTheme.colorScheme.onPrimary
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun sanitizeDecimalInput(raw: String): String {
    val sb = StringBuilder()
    var hasDot = false
    for (ch in raw) {
        when {
            ch.isDigit() -> sb.append(ch)
            ch == '.' && !hasDot -> {
                hasDot = true
                sb.append(ch)
            }
        }
        if (sb.length >= 6) break
    }
    return sb.toString()
}

private fun formatGrowthNumber(value: Double): String {
    if (!value.isFinite()) return "10"
    val rounded = value.roundToInt()
    return if (kotlin.math.abs(value - rounded.toDouble()) < 0.001) {
        rounded.toString()
    } else {
        String.format(Locale.US, "%.1f", value)
    }
}
