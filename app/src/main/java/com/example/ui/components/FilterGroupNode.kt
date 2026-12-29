package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FileCopy
import androidx.compose.material.icons.rounded.Functions
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.model.AstMatchMode
import com.example.domain.model.AstTimeframe
import com.example.domain.model.CompareOp
import com.example.domain.model.Operand
import com.example.domain.model.ScreenerConditionConfig
import com.example.domain.model.ScreenerConditionInstance
import com.example.domain.model.ScreenerNode
import com.example.ui.theme.LocalMarketColors

/**
 * Self-referencing Chartink-style compact collapsible recursive AST node composable.
 * Supports infinite nesting of [ScreenerNode.Group] and [ScreenerNode.Rule] nodes with
 * 14.dp per-level indentation, subtle vertical guide lines, ~34.dp single-row headers,
 * inline match-mode + AT_LEAST_N stepper, Duplicate/Copy/Paste/Toggle/Delete controls,
 * and slim 28.dp "+ Filter" / "+ Sub-group" / "fx" pill buttons.
 */
@Composable
fun FilterGroupNode(
    node: ScreenerNode.Group,
    depth: Int = 0,
    hasClipboard: Boolean = false,
    onUpdate: (ScreenerNode.Group) -> Unit = {},
    onUpdateGroupById: ((targetGroupId: String, (ScreenerNode.Group) -> ScreenerNode.Group) -> Unit)? = null,
    onDuplicateGroupById: ((targetGroupId: String) -> Unit)? = null,
    onDeleteGroupById: ((targetGroupId: String) -> Unit)? = null,
    onDuplicate: () -> Unit = {},
    onCopy: (ScreenerNode) -> Unit = {},
    onPaste: (targetGroupId: String) -> Unit = {},
    onDelete: () -> Unit = {},
    onAddFilter: (targetGroupId: String) -> Unit = {},
    onAddFormula: (targetGroupId: String) -> Unit = {},
    onAddSubGroup: (targetGroupId: String) -> Unit = {},
    onEditRule: (groupId: String, rule: ScreenerNode.Rule) -> Unit = { _, _ -> },
    onDuplicateRule: (ruleId: String) -> Unit = {},
    onDeleteRule: (ruleId: String) -> Unit = {},
    onToggleRuleEnabled: (ruleId: String, enabled: Boolean) -> Unit = { _, _ -> },
    onUpdateLegacyInstance: (ruleId: String, (ScreenerConditionConfig) -> ScreenerConditionConfig) -> Unit = { _, _ -> },
    expandedLegacyIds: Map<String, Boolean> = emptyMap(),
    onSetLegacyExpanded: (String, Boolean) -> Unit = { _, _ -> },
    onRenameGroup: ((ScreenerNode.Group) -> Unit)? = null,
    isRoot: Boolean = depth == 0
) {
    val applySelfUpdate: ((ScreenerNode.Group) -> ScreenerNode.Group) -> Unit = { transform ->
        if (onUpdateGroupById != null) {
            onUpdateGroupById(node.id, transform)
        } else {
            onUpdate(transform(node))
        }
    }
    val marketColors = LocalMarketColors.current
    if (depth > 12) {
        Text(
            text = "Max nesting depth reached (${node.label.ifBlank { "Sub-group" }})",
            style = MaterialTheme.typography.labelSmall,
            color = marketColors.subtleText,
            modifier = Modifier.padding(start = 14.dp, top = 2.dp, bottom = 2.dp)
        )
        return
    }
    val guideColor = marketColors.cardBorder.copy(alpha = 0.65f)
    val activeChildrenCount = remember(node.children) { node.children.count { it.isActive } }
    val maxN = activeChildrenCount.coerceAtLeast(1)
    val clampedN = node.minMatches.coerceIn(1, maxN)
    var showModeMenu by remember(node.id) { mutableStateOf(false) }

    val rowAlpha = if (node.isActive) 1f else 0.52f
    val containerModifier = if (isRoot) {
        Modifier
            .fillMaxWidth()
            .testTag("ast_group_node_${node.id}")
    } else {
        Modifier
            .fillMaxWidth()
            .padding(start = 14.dp)
            .drawBehind {
                drawLine(
                    color = guideColor,
                    start = Offset(x = (-7).dp.toPx(), y = 0f),
                    end = Offset(x = (-7).dp.toPx(), y = size.height),
                    strokeWidth = 1.dp.toPx()
                )
            }
            .testTag("ast_group_node_${node.id}")
    }

    Column(
        modifier = containerModifier,
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        // Ultra-compact single-row group header (~34.dp)
        Surface(
            shape = RoundedCornerShape(7.dp),
            color = when {
                !node.isActive -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.16f)
                isRoot -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.34f)
                else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.24f)
            },
            border = BorderStroke(
                width = if (isRoot) 1.dp else 0.75.dp,
                color = if (node.isActive && isRoot) {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.42f)
                } else {
                    marketColors.cardBorder.copy(alpha = 0.6f)
                }
            ),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 34.dp)
                .alpha(rowAlpha)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                // Expand/Collapse chevron
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(26.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .clickable { applySelfUpdate { it.copy(isExpanded = !it.isExpanded) } }
                        .testTag("ast_group_chevron_${node.id}")
                ) {
                    Icon(
                        imageVector = if (node.isExpanded) Icons.Rounded.ExpandMore else Icons.Rounded.ChevronRight,
                        contentDescription = if (node.isExpanded) "Collapse group" else "Expand group",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                }

                // Match-mode selector kept outside horizontalScroll so DropdownMenu anchors cleanly inside ModalBottomSheet
                val modeColor = when (node.matchMode) {
                    AstMatchMode.ALL -> MaterialTheme.colorScheme.primary
                    AstMatchMode.ANY -> MaterialTheme.colorScheme.tertiary
                    AstMatchMode.AT_LEAST_N -> MaterialTheme.colorScheme.secondary
                    AstMatchMode.NONE -> MaterialTheme.colorScheme.error
                }
                Box {
                    Surface(
                        shape = RoundedCornerShape(5.dp),
                        color = modeColor.copy(alpha = 0.16f),
                        border = BorderStroke(0.8.dp, modeColor.copy(alpha = 0.5f)),
                        modifier = Modifier
                            .height(22.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .clickable { showModeMenu = true }
                            .testTag("ast_group_mode_${node.id}")
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.padding(horizontal = 6.dp)
                        ) {
                            Text(
                                text = when (node.matchMode) {
                                    AstMatchMode.AT_LEAST_N -> "ANY $clampedN"
                                    else -> node.matchMode.shortLabel
                                },
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = modeColor,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                    DropdownMenu(
                        expanded = showModeMenu,
                        onDismissRequest = { showModeMenu = false }
                    ) {
                        AstMatchMode.entries.forEach { mode ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = when (mode) {
                                            AstMatchMode.ALL -> "ALL — Match every filter"
                                            AstMatchMode.ANY -> "ANY — Match at least 1"
                                            AstMatchMode.AT_LEAST_N -> "ANY N — Match at least N"
                                            AstMatchMode.NONE -> "NONE — Exclude matches"
                                        },
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                },
                                onClick = {
                                    showModeMenu = false
                                    applySelfUpdate { current ->
                                        val currentActive = current.children.count { it.isActive }.coerceAtLeast(1)
                                        val nextN = if (mode == AstMatchMode.AT_LEAST_N) {
                                            current.minMatches.coerceIn(if (currentActive >= 2) 2 else 1, currentActive)
                                        } else {
                                            current.minMatches.coerceIn(1, currentActive)
                                        }
                                        current.copy(matchMode = mode, minMatches = nextN)
                                    }
                                }
                            )
                        }
                    }
                }

                // Scrollable inline stepper + label so nothing ever collides on narrow phones
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (node.matchMode == AstMatchMode.AT_LEAST_N) {
                        CompactMiniStepper(
                            value = clampedN,
                            maxValue = maxN,
                            onDecrement = {
                                applySelfUpdate { current ->
                                    val currentActive = current.children.count { it.isActive }.coerceAtLeast(1)
                                    current.copy(minMatches = (current.minMatches.coerceIn(1, currentActive) - 1).coerceAtLeast(1))
                                }
                            },
                            onIncrement = {
                                applySelfUpdate { current ->
                                    val currentActive = current.children.count { it.isActive }.coerceAtLeast(1)
                                    current.copy(minMatches = (current.minMatches.coerceIn(1, currentActive) + 1).coerceAtMost(currentActive))
                                }
                            },
                            testTagPrefix = "ast_group_step_${node.id}"
                        )
                    }

                    val headerLabel = buildString {
                        if (node.label.isNotBlank()) {
                            append(node.label)
                        } else {
                            append(
                                when (node.matchMode) {
                                    AstMatchMode.ALL -> "All of (${node.children.size})"
                                    AstMatchMode.ANY -> "Any of (${node.children.size})"
                                    AstMatchMode.AT_LEAST_N -> "of ${node.children.size}"
                                    AstMatchMode.NONE -> "None of (${node.children.size})"
                                }
                            )
                        }
                    }
                    Text(
                        text = headerLabel,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = if (onRenameGroup != null && !isRoot) {
                            Modifier.clickable { onRenameGroup(node) }
                        } else Modifier
                    )
                }

                // Inline compact action icons: Duplicate, Copy, Paste, Toggle (0.75f), Delete
                if (!isRoot && onRenameGroup != null) {
                    CompactActionIcon(
                        icon = Icons.Rounded.Edit,
                        contentDescription = "Rename group",
                        tint = marketColors.subtleText,
                        onClick = { onRenameGroup(node) },
                        testTag = "ast_group_rename_${node.id}"
                    )
                }
                if (!isRoot) {
                    CompactActionIcon(
                        icon = Icons.Rounded.ContentCopy,
                        contentDescription = "Duplicate group",
                        tint = Color(0xFFE67E22),
                        onClick = {
                            if (onDuplicateGroupById != null) onDuplicateGroupById(node.id) else onDuplicate()
                        },
                        testTag = "ast_group_duplicate_${node.id}"
                    )
                }
                CompactActionIcon(
                    icon = Icons.Rounded.FileCopy,
                    contentDescription = "Copy group",
                    tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
                    onClick = { onCopy(node) },
                    testTag = "ast_group_copy_${node.id}"
                )
                if (hasClipboard) {
                    CompactActionIcon(
                        icon = Icons.Rounded.ContentPaste,
                        contentDescription = "Paste node into group",
                        tint = MaterialTheme.colorScheme.tertiary,
                        onClick = { onPaste(node.id) },
                        testTag = "ast_group_paste_${node.id}"
                    )
                }
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .width(40.dp)
                        .height(28.dp)
                ) {
                    Switch(
                        checked = node.isActive,
                        onCheckedChange = { checked -> applySelfUpdate { it.copy(isActive = checked) } },
                        modifier = Modifier
                            .scale(0.75f)
                            .testTag("ast_group_toggle_${node.id}")
                    )
                }
                if (!isRoot) {
                    CompactActionIcon(
                        icon = Icons.Rounded.Close,
                        contentDescription = "Delete group",
                        tint = MaterialTheme.colorScheme.error.copy(alpha = 0.85f),
                        onClick = {
                            if (onDeleteGroupById != null) onDeleteGroupById(node.id) else onDelete()
                        },
                        testTag = "ast_group_delete_${node.id}"
                    )
                }
            }
        }

        // Expanded recursive children + slim action pills (non-animated to avoid AnimatedVisibility crashes/artifacts inside ModalBottomSheet)
        if (node.isExpanded) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                node.children.forEachIndexed { childIndex, child ->
                    key("${childIndex}_${child.id}") {
                        when (child) {
                            is ScreenerNode.Group -> {
                                FilterGroupNode(
                                    node = child,
                                    depth = depth + 1,
                                    hasClipboard = hasClipboard,
                                    onUpdate = { updatedSub ->
                                        onUpdate(
                                            node.copy(
                                                children = node.children.map {
                                                    if (it.id == child.id) updatedSub else it
                                                }
                                            )
                                        )
                                    },
                                    onUpdateGroupById = onUpdateGroupById,
                                    onDuplicateGroupById = onDuplicateGroupById,
                                    onDeleteGroupById = onDeleteGroupById,
                                    onDuplicate = {
                                        if (onDuplicateGroupById != null) {
                                            onDuplicateGroupById(child.id)
                                        } else {
                                            val idx = node.children.indexOfFirst { it.id == child.id }
                                            if (idx >= 0) {
                                                val clone = com.example.domain.model.ScreenerAstTree.deepCloneWithNewIds(child)
                                                val next = node.children.toMutableList().apply { add(idx + 1, clone) }
                                                onUpdate(node.copy(children = next))
                                            }
                                        }
                                    },
                                    onCopy = onCopy,
                                    onPaste = onPaste,
                                    onDelete = {
                                        if (onDeleteGroupById != null) {
                                            onDeleteGroupById(child.id)
                                        } else {
                                            onUpdate(node.copy(children = node.children.filterNot { it.id == child.id }))
                                        }
                                    },
                                    onAddFilter = onAddFilter,
                                    onAddFormula = onAddFormula,
                                    onAddSubGroup = onAddSubGroup,
                                    onEditRule = onEditRule,
                                    onDuplicateRule = onDuplicateRule,
                                    onDeleteRule = onDeleteRule,
                                    onToggleRuleEnabled = onToggleRuleEnabled,
                                    onUpdateLegacyInstance = onUpdateLegacyInstance,
                                    expandedLegacyIds = expandedLegacyIds,
                                    onSetLegacyExpanded = onSetLegacyExpanded,
                                    onRenameGroup = onRenameGroup,
                                    isRoot = false
                                )
                            }
                            is ScreenerNode.Rule -> {
                                val legacy = child.legacyInstance
                                if (legacy != null) {
                                    CompactLegacyRuleNode(
                                        rule = child,
                                        instance = legacy,
                                        depth = depth + 1,
                                        expanded = expandedLegacyIds[child.id] == true,
                                        onToggleExpanded = {
                                            onSetLegacyExpanded(child.id, expandedLegacyIds[child.id] != true)
                                        },
                                        onSetExpanded = { exp -> onSetLegacyExpanded(child.id, exp) },
                                        onDuplicate = { onDuplicateRule(child.id) },
                                        onCopy = { onCopy(child) },
                                        onToggleEnabled = { checked -> onToggleRuleEnabled(child.id, checked) },
                                        onDelete = { onDeleteRule(child.id) },
                                        onUpdateSectionConfig = { transform -> onUpdateLegacyInstance(child.id, transform) }
                                    )
                                } else {
                                    CompactAstRuleRow(
                                        rule = child,
                                        depth = depth + 1,
                                        onEdit = { onEditRule(node.id, child) },
                                        onDuplicate = { onDuplicateRule(child.id) },
                                        onCopy = { onCopy(child) },
                                        onToggleEnabled = { checked -> onToggleRuleEnabled(child.id, checked) },
                                        onDelete = { onDeleteRule(child.id) }
                                    )
                                }
                            }
                        }
                    }
                }

                // Bottom slim 28.dp pills: "+ Filter", "+ Sub-group", and "fx"
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = if (isRoot) 2.dp else 14.dp, top = 2.dp, bottom = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SlimActionPill(
                        icon = Icons.Rounded.Add,
                        label = "+ Filter",
                        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                        contentColor = MaterialTheme.colorScheme.primary,
                        onClick = { onAddFilter(node.id) },
                        testTag = "ast_group_add_filter_${node.id}"
                    )
                    SlimActionPill(
                        icon = Icons.Rounded.CreateNewFolder,
                        label = "+ Sub-group",
                        containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        onClick = { onAddSubGroup(node.id) },
                        testTag = "ast_group_add_subgroup_${node.id}"
                    )
                    SlimActionPill(
                        icon = Icons.Rounded.Functions,
                        label = "fx",
                        containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.6f),
                        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                        onClick = { onAddFormula(node.id) },
                        testTag = "ast_group_add_formula_${node.id}"
                    )
                }
            }
        }
    }
}

@Composable
private fun CompactAstRuleRow(
    rule: ScreenerNode.Rule,
    depth: Int,
    onEdit: () -> Unit,
    onDuplicate: () -> Unit,
    onCopy: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit,
    onDelete: () -> Unit
) {
    val marketColors = LocalMarketColors.current
    val guideColor = marketColors.cardBorder.copy(alpha = 0.55f)
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(0.7.dp, marketColors.cardBorder.copy(alpha = 0.55f)),
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = if (depth > 0) 14.dp else 0.dp)
            .drawBehind {
                if (depth > 0) {
                    drawLine(
                        color = guideColor,
                        start = Offset(x = (-7).dp.toPx(), y = 0f),
                        end = Offset(x = (-7).dp.toPx(), y = size.height),
                        strokeWidth = 1.dp.toPx()
                    )
                }
            }
            .heightIn(min = 32.dp)
            .alpha(if (rule.isActive) 1f else 0.48f)
            .testTag("ast_rule_row_${rule.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onEdit)
                .padding(horizontal = 6.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                OperandToken(operand = rule.left)
                Text(
                    text = rule.operator.label,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    softWrap = false
                )
                OperandToken(operand = rule.right)
            }
            CompactActionIcon(
                icon = Icons.Rounded.ContentCopy,
                contentDescription = "Duplicate rule",
                tint = Color(0xFFE67E22),
                onClick = onDuplicate,
                testTag = "ast_rule_duplicate_${rule.id}"
            )
            CompactActionIcon(
                icon = Icons.Rounded.FileCopy,
                contentDescription = "Copy rule",
                tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
                onClick = onCopy,
                testTag = "ast_rule_copy_${rule.id}"
            )
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .width(34.dp)
                    .height(24.dp)
            ) {
                Switch(
                    checked = rule.isActive,
                    onCheckedChange = onToggleEnabled,
                    modifier = Modifier
                        .scale(0.60f)
                        .testTag("ast_rule_toggle_${rule.id}")
                )
            }
            CompactActionIcon(
                icon = Icons.Rounded.Close,
                contentDescription = "Delete rule",
                tint = MaterialTheme.colorScheme.error.copy(alpha = 0.85f),
                onClick = onDelete,
                testTag = "ast_rule_delete_${rule.id}"
            )
        }
    }
}

@Composable
private fun OperandToken(operand: Operand) {
    when (operand) {
        is Operand.Constant -> {
            Surface(
                shape = RoundedCornerShape(4.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                border = BorderStroke(0.6.dp, LocalMarketColors.current.cardBorder)
            ) {
                Text(
                    text = operand.displayText(includeTimeframe = false),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                )
            }
        }
        is Operand.Indicator -> {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                if (operand.timeframe != AstTimeframe.LATEST) {
                    Text(
                        text = operand.timeframe.label,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = LocalMarketColors.current.subtleText,
                        maxLines = 1,
                        softWrap = false
                    )
                }
                Text(
                    text = operand.displayText(includeTimeframe = false),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
        is Operand.CustomFormula -> {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = operand.timeframe.label,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = LocalMarketColors.current.subtleText,
                    maxLines = 1,
                    softWrap = false
                )
                Text(
                    text = operand.displayName,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    color = MaterialTheme.colorScheme.tertiary,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}

@Composable
private fun CompactLegacyRuleNode(
    rule: ScreenerNode.Rule,
    instance: ScreenerConditionInstance,
    depth: Int,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    onSetExpanded: (Boolean) -> Unit,
    onDuplicate: () -> Unit,
    onCopy: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit,
    onDelete: () -> Unit,
    onUpdateSectionConfig: ((ScreenerConditionConfig) -> ScreenerConditionConfig) -> Unit
) {
    val marketColors = LocalMarketColors.current
    val guideColor = marketColors.cardBorder.copy(alpha = 0.55f)
    val subtitle = remember(instance) { buildConditionInstanceSubtitle(instance) }
    val displayTitle = remember(instance.type, instance.labelHint) {
        val hint = instance.labelHint?.trim()?.takeIf {
            it.isNotEmpty() && !it.equals("Daily", true) && !it.startsWith("Multi-TF", true) &&
                !instance.type.title.contains(it, ignoreCase = true)
        }
        if (hint != null) "${instance.type.title} ($hint)" else instance.type.title
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = if (depth > 0) 14.dp else 0.dp)
            .drawBehind {
                if (depth > 0) {
                    drawLine(
                        color = guideColor,
                        start = Offset(x = (-7).dp.toPx(), y = 0f),
                        end = Offset(x = (-7).dp.toPx(), y = size.height),
                        strokeWidth = 1.dp.toPx()
                    )
                }
            }
            .testTag("ast_legacy_rule_${rule.id}")
    ) {
        if (!expanded) {
            Surface(
                shape = RoundedCornerShape(6.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(0.7.dp, marketColors.cardBorder.copy(alpha = 0.55f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 32.dp)
                    .alpha(if (rule.isActive) 1f else 0.48f)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onToggleExpanded)
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = "Expand filter",
                        tint = marketColors.subtleText,
                        modifier = Modifier.size(15.dp)
                    )
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .horizontalScroll(rememberScrollState()),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Text(
                            text = displayTitle,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.SemiBold
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            softWrap = false
                        )
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = marketColors.subtleText,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                    CompactActionIcon(
                        icon = Icons.Rounded.ContentCopy,
                        contentDescription = "Duplicate rule",
                        tint = Color(0xFFE67E22),
                        onClick = onDuplicate,
                        testTag = "ast_rule_duplicate_${rule.id}"
                    )
                    CompactActionIcon(
                        icon = Icons.Rounded.FileCopy,
                        contentDescription = "Copy rule",
                        tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
                        onClick = onCopy,
                        testTag = "ast_rule_copy_${rule.id}"
                    )
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .width(34.dp)
                            .height(24.dp)
                    ) {
                        Switch(
                            checked = rule.isActive,
                            onCheckedChange = onToggleEnabled,
                            modifier = Modifier
                                .scale(0.60f)
                                .testTag("ast_rule_toggle_${rule.id}")
                        )
                    }
                    CompactActionIcon(
                        icon = Icons.Rounded.Close,
                        contentDescription = "Delete rule",
                        tint = MaterialTheme.colorScheme.error.copy(alpha = 0.85f),
                        onClick = onDelete,
                        testTag = "ast_rule_delete_${rule.id}"
                    )
                }
            }
        } else {
            ConditionInstanceCard(
                instance = instance.copy(enabled = rule.isActive),
                expanded = true,
                onToggleExpanded = onToggleExpanded,
                onSetExpanded = onSetExpanded,
                onToggleEnabled = onToggleEnabled,
                onRemove = onDelete,
                onUpdateSectionConfig = onUpdateSectionConfig
            )
        }
    }
}

@Composable
private fun CompactMiniStepper(
    value: Int,
    maxValue: Int,
    onDecrement: () -> Unit,
    onIncrement: () -> Unit,
    testTagPrefix: String
) {
    Surface(
        shape = RoundedCornerShape(5.dp),
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
        border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
        modifier = Modifier.height(22.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(1.dp),
            modifier = Modifier.padding(horizontal = 2.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(20.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .clickable(enabled = value > 1, onClick = onDecrement)
                    .testTag("${testTagPrefix}_minus")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Remove,
                    contentDescription = "Decrease min matches",
                    modifier = Modifier.size(12.dp)
                )
            }
            Text(
                text = "$value/$maxValue",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold
                ),
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.padding(horizontal = 2.dp)
            )
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(20.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .clickable(enabled = value < maxValue, onClick = onIncrement)
                    .testTag("${testTagPrefix}_plus")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = "Increase min matches",
                    modifier = Modifier.size(12.dp)
                )
            }
        }
    }
}

@Composable
private fun CompactActionIcon(
    icon: ImageVector,
    contentDescription: String,
    tint: Color,
    onClick: () -> Unit,
    testTag: String
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(24.dp)
            .clip(RoundedCornerShape(5.dp))
            .clickable(onClick = onClick)
            .testTag(testTag)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(13.5.dp)
        )
    }
}

@Composable
private fun SlimActionPill(
    icon: ImageVector,
    label: String,
    containerColor: Color,
    contentColor: Color,
    onClick: () -> Unit,
    testTag: String
) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = containerColor,
        border = BorderStroke(0.75.dp, contentColor.copy(alpha = 0.35f)),
        onClick = onClick,
        modifier = Modifier
            .height(28.dp)
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(13.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Bold
                ),
                color = contentColor,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}
