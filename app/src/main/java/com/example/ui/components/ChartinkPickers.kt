package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Numbers
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import com.example.domain.model.AstIndicatorCatalog
import com.example.domain.model.AstIndicatorMeta
import com.example.domain.model.AstTimeframe
import com.example.domain.model.CompareOp
import com.example.domain.model.Operand
import com.example.domain.model.SavedScreener
import com.example.domain.model.formatAstNumber
import com.example.ui.theme.LocalMarketColors
import java.util.Locale

internal val CHARTINK_OFFSET_OPTIONS: List<Pair<Int, String>> = listOf(
    0 to "0 (Current/Live)",
    1 to "-1 (Previous)",
    2 to "-2",
    3 to "-3",
    4 to "-4",
    5 to "-5",
    10 to "-10",
    20 to "-20",
    26 to "-26"
)

internal val CHARTINK_ARITHMETIC_OPS: List<Pair<String, String>> = listOf(
    "+" to "+ (Add)",
    "-" to "- (Subtract)",
    "*" to "* (Multiply)",
    "/" to "/ (Divide)"
)

/**
 * Searchable Chartink-style indicator, score, number, and timeframe/offset picker.
 * Strictly deduplicated via `distinctBy { it.key }` from [AstIndicatorCatalog.items].
 */
@Composable
fun ChartinkIndicatorPickerDialog(
    initialOperand: Operand,
    isRightOperand: Boolean,
    allowTextValue: Boolean = false,
    onDismiss: () -> Unit,
    onSelectOperand: (Operand) -> Unit
) {
    val marketColors = LocalMarketColors.current
    var searchQuery by remember { mutableStateOf("") }
    var selectedTf by remember(initialOperand) {
        mutableStateOf(
            when (initialOperand) {
                is Operand.Indicator -> initialOperand.timeframe
                is Operand.CustomFormula -> initialOperand.timeframe
                else -> AstTimeframe.DAILY
            }
        )
    }
    var selectedOffset by remember(initialOperand) {
        mutableStateOf(if (initialOperand is Operand.Indicator) initialOperand.offset.coerceAtLeast(0) else 0)
    }
    var numberInput by remember(initialOperand) {
        mutableStateOf(
            when (initialOperand) {
                is Operand.Constant -> formatAstNumber(initialOperand.value)
                else -> "60"
            }
        )
    }
    var textInput by remember(initialOperand) {
        mutableStateOf(if (initialOperand is Operand.TextValue) initialOperand.value else "")
    }
    var periodInput by remember(initialOperand) {
        mutableStateOf(
            if (initialOperand is Operand.Indicator && initialOperand.params.isNotEmpty()) {
                formatAstNumber(initialOperand.params.first())
            } else ""
        )
    }
    var selectedRangeMode by remember(initialOperand) {
        mutableStateOf(
            if (initialOperand is Operand.Indicator) {
                initialOperand.rangeMode
            } else {
                com.example.domain.model.PriceIndicatorRangeMode.SINGLE
            }
        )
    }
    var rangeLengthInput by remember(initialOperand) {
        mutableStateOf(
            if (initialOperand is Operand.Indicator) {
                initialOperand.rangeLength.coerceIn(1, 500).toString()
            } else "20"
        )
    }

    val allItems = remember { AstIndicatorCatalog.items.distinctBy { it.key } }
    val filteredItems = remember(allItems, searchQuery) {
        if (searchQuery.isBlank()) allItems
        else allItems.filter { meta -> AstIndicatorCatalog.matchesQuery(meta, searchQuery) }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "Select an indicator/formula",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    singleLine = true,
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                    },
                    placeholder = {
                        Text(
                            text = "Search (BB, Ichimoku, WMA, ATR, HL2, -1...)",
                            style = MaterialTheme.typography.labelSmall
                        )
                    },
                    shape = RoundedCornerShape(9.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("chartink_picker_search")
                )

                // Direct Number constant (especially convenient on RHS)
                if (isRightOperand && !allowTextValue) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        OutlinedTextField(
                            value = numberInput,
                            onValueChange = { raw ->
                                numberInput = raw.filterIndexed { idx, ch ->
                                    ch.isDigit() || ch == '.' || (ch == '-' && idx == 0)
                                }
                            },
                            singleLine = true,
                            label = { Text("Number", fontSize = 11.sp) },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.Numbers,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                            shape = RoundedCornerShape(9.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("chartink_picker_number_input")
                        )
                        Button(
                            onClick = {
                                val parsed = numberInput.toDoubleOrNull()
                                if (parsed != null && parsed.isFinite()) {
                                    onSelectOperand(Operand.Constant(parsed))
                                }
                            },
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("chartink_picker_apply_number")
                        ) {
                            Text("Use", maxLines = 1)
                        }
                    }
                }

                // Direct text value input when comparing Symbol / Sector
                if (isRightOperand && allowTextValue) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        OutlinedTextField(
                            value = textInput,
                            onValueChange = { textInput = it.take(40) },
                            singleLine = true,
                            label = { Text("Text Value (e.g. RELIANCE, IT)", fontSize = 11.sp) },
                            shape = RoundedCornerShape(9.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("chartink_picker_text_input")
                        )
                        Button(
                            onClick = {
                                val cleaned = textInput.trim()
                                if (cleaned.isNotEmpty()) {
                                    onSelectOperand(Operand.TextValue(cleaned))
                                }
                            },
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("chartink_picker_apply_text")
                        ) {
                            Text("Use", maxLines = 1)
                        }
                    }
                }

                // Compact Timeframe selector strip
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AstTimeframe.selectableChartTimeframes.forEach { tf ->
                        FilterChip(
                            selected = selectedTf == tf,
                            onClick = { selectedTf = tf },
                            label = {
                                Text(
                                    text = tf.label,
                                    fontSize = 10.sp,
                                    fontWeight = if (selectedTf == tf) FontWeight.Bold else FontWeight.Normal,
                                    maxLines = 1
                                )
                            },
                            modifier = Modifier.testTag("chartink_picker_tf_${tf.name.lowercase(Locale.US)}")
                        )
                    }
                }

                // Compact Offset selector strip (0 = Current/Live, -1 = Previous, -2, ...)
                if (selectedTf != AstTimeframe.LATEST) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CHARTINK_OFFSET_OPTIONS.forEach { (off, offLabel) ->
                            val shortOff = if (off == 0) "0 (Live)" else "-$off"
                            Surface(
                                shape = RoundedCornerShape(7.dp),
                                color = if (selectedOffset == off) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                                },
                                border = BorderStroke(
                                    0.75.dp,
                                    if (selectedOffset == off) MaterialTheme.colorScheme.primary else marketColors.cardBorder
                                ),
                                onClick = { selectedOffset = off },
                                modifier = Modifier
                                    .height(28.dp)
                                    .testTag("chartink_picker_offset_$off")
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.padding(horizontal = 8.dp)
                                ) {
                                    Text(
                                        text = if (off <= 1) offLabel.substringBefore(" ") + if (off == 0) " Live" else " Prev" else shortOff,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.SemiBold
                                        ),
                                        color = if (selectedOffset == off) {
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

                    // Compact Rolling Range (Single / Max N / Min N) + Optional Period N
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        com.example.domain.model.PriceIndicatorRangeMode.entries.forEach { mode ->
                            val isSelected = selectedRangeMode == mode
                            Surface(
                                shape = RoundedCornerShape(7.dp),
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.secondaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                                },
                                border = BorderStroke(
                                    0.75.dp,
                                    if (isSelected) MaterialTheme.colorScheme.primary else marketColors.cardBorder
                                ),
                                onClick = { selectedRangeMode = mode },
                                modifier = Modifier
                                    .height(28.dp)
                                    .testTag("chartink_picker_range_${mode.name.lowercase(Locale.US)}")
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.padding(horizontal = 7.dp)
                                ) {
                                    Text(
                                        text = mode.shortLabel,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = 10.sp,
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                        ),
                                        color = if (isSelected) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                        if (selectedRangeMode != com.example.domain.model.PriceIndicatorRangeMode.SINGLE) {
                            OutlinedTextField(
                                value = rangeLengthInput,
                                onValueChange = { raw -> rangeLengthInput = raw.filter { it.isDigit() }.take(3) },
                                singleLine = true,
                                placeholder = { Text("N=20", fontSize = 10.sp) },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                textStyle = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                                shape = RoundedCornerShape(7.dp),
                                modifier = Modifier
                                    .width(62.dp)
                                    .testTag("chartink_picker_range_len")
                            )
                        }
                        Spacer(modifier = Modifier.weight(1f))
                        OutlinedTextField(
                            value = periodInput,
                            onValueChange = { raw -> periodInput = raw.filter { it.isDigit() }.take(3) },
                            singleLine = true,
                            placeholder = { Text("Len", fontSize = 10.sp) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            textStyle = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                            shape = RoundedCornerShape(7.dp),
                            modifier = Modifier
                                .width(60.dp)
                                .testTag("chartink_picker_period_input")
                        )
                    }
                }

                // Searchable list of canonical deduplicated indicators / scores
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(240.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    // Direct Number shortcut when user types a numeric query
                    val typedNum = searchQuery.trim().toDoubleOrNull()
                    if (isRightOperand && typedNum != null && typedNum.isFinite()) {
                        item(key = "typed_number_shortcut") {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
                                onClick = { onSelectOperand(Operand.Constant(typedNum)) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("chartink_picker_typed_number")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "Number: ${formatAstNumber(typedNum)}",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        text = "Constant",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = marketColors.subtleText
                                    )
                                }
                            }
                        }
                    }

                    items(
                        items = filteredItems,
                        key = { it.key }
                    ) { meta ->
                        IndicatorPickerRow(
                            meta = meta,
                            onClick = {
                                val isVg = meta.key == com.example.domain.model.UnifiedIndicatorRegistry.CANONICAL_VG_KEY
                                val effectiveTf = when {
                                    !meta.supportsOffset -> AstTimeframe.LATEST
                                    isVg && selectedTf == AstTimeframe.LATEST -> {
                                        when (com.example.data.repository.UnifiedVolumeGainerEngine.globalTimeframe.value) {
                                            com.example.data.repository.VgTimeframe.M1 -> AstTimeframe.M1
                                            com.example.data.repository.VgTimeframe.M5 -> AstTimeframe.M5
                                            com.example.data.repository.VgTimeframe.M10 -> AstTimeframe.M10
                                            com.example.data.repository.VgTimeframe.M15 -> AstTimeframe.M15
                                            com.example.data.repository.VgTimeframe.M30 -> AstTimeframe.M30
                                            com.example.data.repository.VgTimeframe.H1 -> AstTimeframe.H1
                                            com.example.data.repository.VgTimeframe.D1 -> AstTimeframe.DAILY
                                            com.example.data.repository.VgTimeframe.W1 -> AstTimeframe.WEEKLY
                                        }
                                    }
                                    else -> selectedTf
                                }
                                val effectiveOff = if (!meta.supportsOffset || effectiveTf == AstTimeframe.LATEST) 0 else selectedOffset
                                val params = if (meta.defaultParams.isNotEmpty()) {
                                    val p = periodInput.toDoubleOrNull()?.takeIf { it > 0.0 }?.coerceIn(1.0, 500.0)
                                        ?: meta.defaultParams.first()
                                    listOf(p)
                                } else {
                                    emptyList()
                                }
                                val effRangeMode = if (!meta.supportsOffset || isVg || effectiveTf == AstTimeframe.LATEST) {
                                    com.example.domain.model.PriceIndicatorRangeMode.SINGLE
                                } else {
                                    selectedRangeMode
                                }
                                val effRangeLen = (rangeLengthInput.toIntOrNull() ?: 20).coerceIn(2, 500)
                                onSelectOperand(
                                    Operand.Indicator(
                                        timeframe = effectiveTf,
                                        offset = effectiveOff,
                                        key = meta.key,
                                        params = params,
                                        rangeMode = effRangeMode,
                                        rangeLength = effRangeLen
                                    )
                                )
                            }
                        )
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
private fun IndicatorPickerRow(
    meta: AstIndicatorMeta,
    onClick: () -> Unit
) {
    val marketColors = LocalMarketColors.current
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
        border = BorderStroke(0.7.dp, marketColors.cardBorder.copy(alpha = 0.7f)),
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("chartink_picker_item_${meta.key}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = meta.label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = meta.category,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                color = marketColors.subtleText,
                modifier = Modifier.padding(start = 8.dp)
            )
        }
    }
}

/**
 * Compact inline dropdown to edit a token's timeframe and candle offset (`0`, `-1`, `-2`...).
 */
@Composable
fun ChartinkTimeframeOffsetMenu(
    expanded: Boolean,
    currentTimeframe: AstTimeframe,
    currentOffset: Int,
    onDismiss: () -> Unit,
    onSelect: (AstTimeframe, Int) -> Unit
) {
    val marketColors = LocalMarketColors.current
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        modifier = Modifier.heightIn(max = 360.dp)
    ) {
        Text(
            text = "Timeframe",
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
        )
        AstTimeframe.selectableChartTimeframes.forEach { tf ->
            DropdownMenuItem(
                text = {
                    Text(
                        text = tf.label,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = if (tf == currentTimeframe) FontWeight.Bold else FontWeight.Normal,
                        color = if (tf == currentTimeframe) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                    )
                },
                onClick = {
                    val nextOff = if (tf == AstTimeframe.LATEST) 0 else currentOffset
                    onSelect(tf, nextOff)
                    onDismiss()
                }
            )
        }
        if (currentTimeframe != AstTimeframe.LATEST) {
            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp), color = marketColors.cardBorder)
            Text(
                text = "Candle Offset",
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
            )
            CHARTINK_OFFSET_OPTIONS.forEach { (off, label) ->
                DropdownMenuItem(
                    text = {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = if (off == currentOffset) FontWeight.Bold else FontWeight.Normal,
                            color = if (off == currentOffset) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                        )
                    },
                    onClick = {
                        onSelect(currentTimeframe, off)
                        onDismiss()
                    }
                )
            }
        }
    }
}

/**
 * Grouped operator dropdown (`Select an operation`) with Comparison Operations,
 * Arithmetic Operations (`+`, `-`, `*`, `/`), and Utility (`Remove all on right`).
 */
@Composable
fun ChartinkOperatorMenu(
    expanded: Boolean,
    currentOperator: CompareOp,
    onDismiss: () -> Unit,
    onSelectComparison: (CompareOp) -> Unit,
    onSelectArithmetic: (String) -> Unit,
    onRemoveAllOnRight: () -> Unit
) {
    val marketColors = LocalMarketColors.current
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        modifier = Modifier.heightIn(max = 380.dp)
    ) {
        Text(
            text = "Comparison Operations",
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
        )
        CompareOp.entries.forEach { op ->
            DropdownMenuItem(
                text = {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = op.symbol,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (op == currentOperator) FontWeight.ExtraBold else FontWeight.SemiBold,
                            color = if (op == currentOperator) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                        )
                        val hintText = when (op) {
                            CompareOp.GT -> "Greater"
                            CompareOp.GTE -> "At least"
                            CompareOp.LT -> "Less"
                            CompareOp.LTE -> "At most"
                            CompareOp.EQ -> "Equal"
                            CompareOp.NEQ -> "Not equal"
                            CompareOp.CROSSES_ABOVE -> "↗"
                            CompareOp.CROSSES_BELOW -> "↘"
                        }
                        if (hintText != op.symbol) {
                            Text(
                                text = hintText,
                                style = MaterialTheme.typography.labelSmall,
                                color = marketColors.subtleText,
                                modifier = Modifier.padding(start = 10.dp)
                            )
                        }
                    }
                },
                onClick = {
                    onSelectComparison(op)
                    onDismiss()
                }
            )
        }
        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp), color = marketColors.cardBorder)
        Text(
            text = "Arithmetic Operations",
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.tertiary,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
        )
        CHARTINK_ARITHMETIC_OPS.forEach { (sym, label) ->
            DropdownMenuItem(
                text = {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                },
                onClick = {
                    onSelectArithmetic(sym)
                    onDismiss()
                }
            )
        }
        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp), color = marketColors.cardBorder)
        DropdownMenuItem(
            leadingIcon = {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(16.dp)
                )
            },
            text = {
                Text(
                    text = "Remove all on right",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            },
            onClick = {
                onRemoveAllOnRight()
                onDismiss()
            }
        )
    }
}

/**
 * Compact picker to insert rules from an existing saved screener into a group (`Add Saved Scan`).
 */
@Composable
fun ChartinkSavedScanPickerDialog(
    savedScreeners: List<SavedScreener>,
    onDismiss: () -> Unit,
    onSelectScan: (SavedScreener) -> Unit
) {
    val marketColors = LocalMarketColors.current
    val uniqueScans = remember(savedScreeners) { savedScreeners.distinctBy { it.id } }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "Add Saved Scan",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            if (uniqueScans.isEmpty()) {
                Text(
                    text = "No saved scans available yet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = marketColors.subtleText
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(items = uniqueScans, key = { it.id }) { scan ->
                        Surface(
                            shape = RoundedCornerShape(9.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                            border = BorderStroke(0.75.dp, marketColors.cardBorder),
                            onClick = { onSelectScan(scan) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("pick_saved_scan_${scan.id}")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.BookmarkBorder,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = scan.name,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${scan.effectiveActiveRuleCount} active rules",
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                        color = marketColors.subtleText
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
