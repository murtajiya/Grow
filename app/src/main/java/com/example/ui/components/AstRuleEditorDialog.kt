package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.model.AstCustomFormulaPresets
import com.example.domain.model.AstIndicatorCatalog
import com.example.domain.model.AstTimeframe
import com.example.domain.model.CompareOp
import com.example.domain.model.Operand
import com.example.domain.model.ScreenerAstTree
import com.example.domain.model.ScreenerNode
import com.example.domain.model.formatAstNumber
import com.example.ui.theme.LocalMarketColors

/**
 * Compact dialog for creating or editing a pure recursive AST [ScreenerNode.Rule]
 * supporting [Operand.Constant], [Operand.Indicator], and [Operand.CustomFormula]
 * (e.g., `>> [PV][₹] = (close * volume) / 10000000`).
 */
@Composable
fun AstRuleEditorDialog(
    initialRule: ScreenerNode.Rule? = null,
    onDismiss: () -> Unit,
    onSave: (ScreenerNode.Rule) -> Unit
) {
    val marketColors = LocalMarketColors.current
    val initialLeft = initialRule?.left ?: AstCustomFormulaPresets.PRICE_VOLUME_CR
    val initialOp = initialRule?.operator ?: CompareOp.GT
    val initialRight = initialRule?.right ?: Operand.Constant(2.5)

    var leftKind by remember(initialRule?.id) {
        mutableStateOf(
            when (initialLeft) {
                is Operand.CustomFormula -> "FORMULA"
                is Operand.Indicator -> "INDICATOR"
                is Operand.Constant, is Operand.TextValue -> "CONSTANT"
            }
        )
    }
    var leftTf by remember(initialRule?.id) {
        mutableStateOf(
            when (initialLeft) {
                is Operand.CustomFormula -> initialLeft.timeframe
                is Operand.Indicator -> initialLeft.timeframe
                is Operand.Constant, is Operand.TextValue -> AstTimeframe.DAILY
            }
        )
    }
    var leftOffsetText by remember(initialRule?.id) {
        mutableStateOf(
            if (initialLeft is Operand.Indicator) initialLeft.offset.toString() else "0"
        )
    }
    var leftIndicatorKey by remember(initialRule?.id) {
        mutableStateOf(
            if (initialLeft is Operand.Indicator) initialLeft.key else "close"
        )
    }
    var leftIndicatorParam by remember(initialRule?.id) {
        mutableStateOf(
            if (initialLeft is Operand.Indicator && initialLeft.params.isNotEmpty()) {
                formatAstNumber(initialLeft.params.first())
            } else "20"
        )
    }
    var formulaName by remember(initialRule?.id) {
        mutableStateOf(
            if (initialLeft is Operand.CustomFormula) initialLeft.displayName else AstCustomFormulaPresets.PRICE_VOLUME_CR.displayName
        )
    }
    var formulaExpr by remember(initialRule?.id) {
        mutableStateOf(
            if (initialLeft is Operand.CustomFormula) initialLeft.expression else AstCustomFormulaPresets.PRICE_VOLUME_CR.expression
        )
    }
    var operator by remember(initialRule?.id) { mutableStateOf(initialOp) }
    var rightKind by remember(initialRule?.id) {
        mutableStateOf(if (initialRight is Operand.Indicator) "INDICATOR" else "CONSTANT")
    }
    var rightConstText by remember(initialRule?.id) {
        mutableStateOf(
            if (initialRight is Operand.Constant) formatAstNumber(initialRight.value) else "2.5"
        )
    }
    var rightTf by remember(initialRule?.id) {
        mutableStateOf(if (initialRight is Operand.Indicator) initialRight.timeframe else AstTimeframe.DAILY)
    }
    var rightIndicatorKey by remember(initialRule?.id) {
        mutableStateOf(if (initialRight is Operand.Indicator) initialRight.key else "ema")
    }
    var rightIndicatorParam by remember(initialRule?.id) {
        mutableStateOf(
            if (initialRight is Operand.Indicator && initialRight.params.isNotEmpty()) {
                formatAstNumber(initialRight.params.first())
            } else "20"
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = if (initialRule == null) "Add Formula / Indicator Rule" else "Edit Rule",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = leftKind == "FORMULA",
                        onClick = { leftKind = "FORMULA" },
                        label = { Text("Custom Formula", fontSize = 11.sp) }
                    )
                    FilterChip(
                        selected = leftKind == "INDICATOR",
                        onClick = { leftKind = "INDICATOR" },
                        label = { Text("Indicator", fontSize = 11.sp) }
                    )
                }

                // Timeframe selector
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    AstTimeframe.entries.forEach { tf ->
                        FilterChip(
                            selected = leftTf == tf,
                            onClick = { leftTf = tf },
                            label = { Text(tf.label, fontSize = 10.sp) }
                        )
                    }
                }

                if (leftKind == "FORMULA") {
                    Text(
                        text = "Presets:",
                        style = MaterialTheme.typography.labelSmall,
                        color = marketColors.subtleText
                    )
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        AstCustomFormulaPresets.all.forEach { preset ->
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f),
                                border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.4f)),
                                onClick = {
                                    formulaName = preset.displayName
                                    formulaExpr = preset.expression
                                    leftTf = preset.timeframe
                                }
                            ) {
                                Text(
                                    text = preset.displayName,
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                    OutlinedTextField(
                        value = formulaName,
                        onValueChange = { formulaName = it.take(36) },
                        label = { Text("Display Label") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("ast_formula_name_input")
                    )
                    OutlinedTextField(
                        value = formulaExpr,
                        onValueChange = { formulaExpr = it },
                        label = { Text("Expression (close, open, high, low, volume, ema20...)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("ast_formula_expr_input")
                    )
                } else {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        AstIndicatorCatalog.items.distinctBy { it.key }.forEach { meta ->
                            FilterChip(
                                selected = com.example.domain.model.UnifiedIndicatorRegistry.normalizeKey(leftIndicatorKey) == meta.key,
                                onClick = {
                                    leftIndicatorKey = meta.key
                                    leftTf = meta.defaultTimeframe
                                    if (meta.defaultParams.isNotEmpty()) {
                                        leftIndicatorParam = formatAstNumber(meta.defaultParams.first())
                                    }
                                },
                                label = { Text(meta.label, fontSize = 10.sp) }
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (leftIndicatorKey in AstIndicatorCatalog.parameterizedKeys) {
                            OutlinedTextField(
                                value = leftIndicatorParam,
                                onValueChange = { leftIndicatorParam = it.filter { c -> c.isDigit() } },
                                label = { Text("Period") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f)
                            )
                        }
                        OutlinedTextField(
                            value = leftOffsetText,
                            onValueChange = { leftOffsetText = it.filter { c -> c.isDigit() } },
                            label = { Text("Offset (0=live)") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                // Operator chips
                Text("Operator", style = MaterialTheme.typography.labelSmall, color = marketColors.subtleText)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    CompareOp.entries.forEach { op ->
                        FilterChip(
                            selected = operator == op,
                            onClick = { operator = op },
                            label = { Text(op.symbol, fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                        )
                    }
                }

                // Right Operand
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = rightKind == "CONSTANT",
                        onClick = { rightKind = "CONSTANT" },
                        label = { Text("Number", fontSize = 11.sp) }
                    )
                    FilterChip(
                        selected = rightKind == "INDICATOR",
                        onClick = { rightKind = "INDICATOR" },
                        label = { Text("Indicator", fontSize = 11.sp) }
                    )
                }

                if (rightKind == "CONSTANT") {
                    OutlinedTextField(
                        value = rightConstText,
                        onValueChange = { raw ->
                            rightConstText = raw.filter { it.isDigit() || it == '.' || it == '-' }
                        },
                        label = { Text("Value") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth().testTag("ast_right_const_input")
                    )
                } else {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        AstTimeframe.entries.forEach { tf ->
                            FilterChip(
                                selected = rightTf == tf,
                                onClick = { rightTf = tf },
                                label = { Text(tf.label, fontSize = 10.sp) }
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        AstIndicatorCatalog.items.distinctBy { it.key }.forEach { meta ->
                            FilterChip(
                                selected = com.example.domain.model.UnifiedIndicatorRegistry.normalizeKey(rightIndicatorKey) == meta.key,
                                onClick = {
                                    rightIndicatorKey = meta.key
                                    if (meta.defaultParams.isNotEmpty()) {
                                        rightIndicatorParam = formatAstNumber(meta.defaultParams.first())
                                    }
                                },
                                label = { Text(meta.label, fontSize = 10.sp) }
                            )
                        }
                    }
                    if (rightIndicatorKey in AstIndicatorCatalog.parameterizedKeys) {
                        OutlinedTextField(
                            value = rightIndicatorParam,
                            onValueChange = { rightIndicatorParam = it.filter { c -> c.isDigit() } },
                            label = { Text("Period") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val leftOperand: Operand = if (leftKind == "FORMULA") {
                        Operand.CustomFormula(
                            id = (initialLeft as? Operand.CustomFormula)?.id ?: ScreenerAstTree.nextId("fx"),
                            displayName = formulaName.trim().ifBlank { ">> [Formula]" },
                            timeframe = leftTf,
                            expression = formulaExpr.trim().ifBlank { "(close * volume) / 10000000" }
                        )
                    } else {
                        val params = if (leftIndicatorKey in AstIndicatorCatalog.parameterizedKeys) {
                            listOf((leftIndicatorParam.toDoubleOrNull() ?: 20.0).coerceIn(1.0, 500.0))
                        } else emptyList()
                        Operand.Indicator(
                            timeframe = leftTf,
                            offset = (leftOffsetText.toIntOrNull() ?: 0).coerceIn(0, 200),
                            key = leftIndicatorKey,
                            params = params
                        )
                    }
                    val rightOperand: Operand = if (rightKind == "CONSTANT") {
                        Operand.Constant(rightConstText.toDoubleOrNull() ?: 0.0)
                    } else {
                        val params = if (rightIndicatorKey in AstIndicatorCatalog.parameterizedKeys) {
                            listOf((rightIndicatorParam.toDoubleOrNull() ?: 20.0).coerceIn(1.0, 500.0))
                        } else emptyList()
                        Operand.Indicator(
                            timeframe = rightTf,
                            offset = 0,
                            key = rightIndicatorKey,
                            params = params
                        )
                    }
                    val nextRule = ScreenerNode.Rule(
                        id = initialRule?.id ?: ScreenerAstTree.nextId("rule"),
                        isActive = initialRule?.isActive ?: true,
                        left = leftOperand,
                        operator = operator,
                        right = rightOperand,
                        legacyInstance = null
                    )
                    onSave(nextRule)
                },
                modifier = Modifier.testTag("ast_rule_dialog_save")
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
