package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FileCopy
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.example.domain.model.AstMatchMode
import com.example.domain.model.AstTimeframe
import com.example.domain.model.CompareOp
import com.example.domain.model.Operand
import com.example.domain.model.ScreenerConditionConfig
import com.example.domain.model.ScreenerConditionInstance
import com.example.domain.model.ScreenerNode
import com.example.ui.theme.LocalMarketColors

@Stable
class AstDragState {
    private data class GroupBoundsInfo(val depth: Int, val rect: Rect)
    private data class ChildBoundsInfo(val parentGroupId: String, val index: Int, val rect: Rect)

    private val groupBounds = HashMap<String, GroupBoundsInfo>()
    private val childBounds = HashMap<String, ChildBoundsInfo>()

    var draggingNodeId by mutableStateOf<String?>(null)
        private set
    var dragDeltaY by mutableFloatStateOf(0f)
        private set
    var hoveredGroupId by mutableStateOf<String?>(null)
        private set
    var hoveredInsertIndex by mutableIntStateOf(0)
        private set
    private var forbiddenGroupIds: Set<String> = emptySet()
    private var dragStartPointerRootY: Float = 0f

    fun registerGroupBounds(groupId: String, depth: Int, rect: Rect) {
        groupBounds[groupId] = GroupBoundsInfo(depth, rect)
    }

    fun registerChildBounds(nodeId: String, parentGroupId: String, index: Int, rect: Rect) {
        childBounds[nodeId] = ChildBoundsInfo(parentGroupId, index, rect)
    }

    fun startDrag(node: ScreenerNode) {
        draggingNodeId = node.id
        dragDeltaY = 0f
        forbiddenGroupIds = if (node is ScreenerNode.Group) {
            collectGroupSubtreeIds(node)
        } else {
            emptySet()
        }
        val initialRect = childBounds[node.id]?.rect
        dragStartPointerRootY = initialRect?.center?.y ?: 0f
        updateHoverTarget(dragStartPointerRootY)
    }

    fun updateDragBy(dy: Float) {
        if (draggingNodeId == null) return
        dragDeltaY += dy
        val currentY = dragStartPointerRootY + dragDeltaY
        updateHoverTarget(currentY)
    }

    fun finishDrag(onMove: (nodeId: String, targetGroupId: String, targetIndex: Int) -> Unit) {
        val nodeId = draggingNodeId
        val targetGroupId = hoveredGroupId
        val targetIndex = hoveredInsertIndex
        clear()
        if (nodeId != null && targetGroupId != null) {
            onMove(nodeId, targetGroupId, targetIndex)
        }
    }

    fun clear() {
        draggingNodeId = null
        dragDeltaY = 0f
        hoveredGroupId = null
        hoveredInsertIndex = 0
        forbiddenGroupIds = emptySet()
        dragStartPointerRootY = 0f
    }

    fun pruneStaleIds(root: ScreenerNode.Group) {
        val validIds = HashSet<String>()
        fun walk(g: ScreenerNode.Group) {
            validIds.add(g.id)
            g.children.forEach { c ->
                validIds.add(c.id)
                if (c is ScreenerNode.Group) walk(c)
            }
        }
        walk(root)
        groupBounds.keys.retainAll(validIds)
        childBounds.keys.retainAll(validIds)
    }

    private fun updateHoverTarget(pointerY: Float) {
        val activeNodeId = draggingNodeId ?: return
        val candidateGroup = groupBounds.entries
            .filter { (gid, info) ->
                gid !in forbiddenGroupIds &&
                    pointerY >= info.rect.top - 16f &&
                    pointerY <= info.rect.bottom + 16f
            }
            .maxByOrNull { it.value.depth }
            ?.key

        if (candidateGroup == null) {
            hoveredGroupId = null
            return
        }
        hoveredGroupId = candidateGroup
        val siblingSlots = childBounds.entries
            .filter { (cid, info) -> info.parentGroupId == candidateGroup && cid != activeNodeId }
            .sortedBy { it.value.index }
        var insertIdx = 0
        for (slot in siblingSlots) {
            if (pointerY < slot.value.rect.center.y) {
                break
            }
            insertIdx = slot.value.index + 1
        }
        hoveredInsertIndex = insertIdx.coerceAtLeast(0)
    }

    private fun collectGroupSubtreeIds(group: ScreenerNode.Group): Set<String> {
        val ids = HashSet<String>()
        ids.add(group.id)
        group.children.forEach { child ->
            if (child is ScreenerNode.Group) {
                ids.addAll(collectGroupSubtreeIds(child))
            }
        }
        return ids
    }
}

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
    onAddSavedScan: (targetGroupId: String) -> Unit = {},
    onEditRule: (groupId: String, rule: ScreenerNode.Rule) -> Unit = { _, _ -> },
    onPickRuleOperand: (groupId: String, rule: ScreenerNode.Rule, isRight: Boolean) -> Unit = { _, _, _ -> },
    onUpdateRule: (ruleId: String, (ScreenerNode.Rule) -> ScreenerNode.Rule) -> Unit = { _, _ -> },
    onDuplicateRule: (ruleId: String) -> Unit = {},
    onDeleteRule: (ruleId: String) -> Unit = {},
    onToggleRuleEnabled: (ruleId: String, enabled: Boolean) -> Unit = { _, _ -> },
    onUpdateLegacyInstance: (ruleId: String, (ScreenerConditionConfig) -> ScreenerConditionConfig) -> Unit = { _, _ -> },
    expandedLegacyIds: Map<String, Boolean> = emptyMap(),
    onSetLegacyExpanded: (String, Boolean) -> Unit = { _, _ -> },
    onRenameGroup: ((ScreenerNode.Group) -> Unit)? = null,
    isRoot: Boolean = depth == 0,
    dragState: AstDragState? = null,
    parentGroupId: String? = null,
    indexInParent: Int = 0,
    onMoveNode: ((nodeId: String, targetGroupId: String, targetIndex: Int) -> Unit)? = null
) {
    val applySelfUpdate: ((ScreenerNode.Group) -> ScreenerNode.Group) -> Unit = { transform ->
        if (onUpdateGroupById != null) {
            onUpdateGroupById(node.id, transform)
        } else {
            onUpdate(transform(node))
        }
    }
    val marketColors = LocalMarketColors.current
    val haptic = LocalHapticFeedback.current
    val latestNode by rememberUpdatedState(node)
    val latestOnMoveNode by rememberUpdatedState(onMoveNode)
    val isDraggingSelf = dragState?.draggingNodeId == node.id
    val isDropTargetGroup = dragState != null && dragState.draggingNodeId != null &&
        dragState.hoveredGroupId == node.id && dragState.draggingNodeId != node.id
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

    val rowAlpha = when {
        isDraggingSelf -> 0.85f
        node.isActive -> 1f
        else -> 0.52f
    }
    val baseContainerModifier = if (isRoot) {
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
    val containerModifier = baseContainerModifier
        .zIndex(if (isDraggingSelf) 10f else 0f)
        .graphicsLayer {
            if (isDraggingSelf && dragState != null) {
                translationY = dragState.dragDeltaY
            }
        }
        .onGloballyPositioned { coords ->
            if (dragState != null) {
                val bounds = coords.boundsInRoot()
                dragState.registerGroupBounds(node.id, depth, bounds)
                if (!isRoot && parentGroupId != null) {
                    dragState.registerChildBounds(node.id, parentGroupId, indexInParent, bounds)
                }
            }
        }

    Column(
        modifier = containerModifier,
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        // Chartink-style single-row group header: "Stock passes [all ▾] of the below filters"
        var showAddMenu by remember(node.id) { mutableStateOf(false) }
        val joinLabel = when (node.matchMode) {
            AstMatchMode.ALL -> "all"
            AstMatchMode.ANY -> "any 1"
            AstMatchMode.AT_LEAST_N -> "any $clampedN"
            AstMatchMode.NONE -> "none"
        }
        val dynamicMaxN = maxOf(5, node.children.size.coerceAtLeast(1))
        val modeColor = MaterialTheme.colorScheme.primary

        Surface(
            shape = RoundedCornerShape(8.dp),
            color = when {
                isDropTargetGroup -> MaterialTheme.colorScheme.primary.copy(alpha = 0.09f)
                !node.isActive -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.14f)
                isRoot -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.34f)
                else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.22f)
            },
            border = BorderStroke(
                width = when {
                    isDropTargetGroup || isDraggingSelf -> 1.5.dp
                    isRoot -> 1.dp
                    else -> 0.75.dp
                },
                color = when {
                    isDropTargetGroup || isDraggingSelf -> MaterialTheme.colorScheme.primary
                    node.isActive && isRoot -> MaterialTheme.colorScheme.primary.copy(alpha = 0.38f)
                    else -> marketColors.cardBorder.copy(alpha = 0.6f)
                }
            ),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 38.dp)
                .alpha(rowAlpha)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                if (!isRoot && dragState != null && onMoveNode != null) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(width = 22.dp, height = 28.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .pointerInput(node.id) {
                                detectDragGestures(
                                    onDragStart = {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        dragState.startDrag(latestNode)
                                    },
                                    onDrag = { change, dragAmount ->
                                        change.consume()
                                        dragState.updateDragBy(dragAmount.y)
                                    },
                                    onDragEnd = {
                                        val moveCb = latestOnMoveNode
                                        if (moveCb != null) {
                                            dragState.finishDrag(moveCb)
                                        } else {
                                            dragState.clear()
                                        }
                                    },
                                    onDragCancel = {
                                        dragState.clear()
                                    }
                                )
                            }
                            .testTag("ast_group_drag_${node.id}")
                    ) {
                        SixDotDragHandle(
                            tint = if (isDraggingSelf) MaterialTheme.colorScheme.primary else marketColors.subtleText.copy(alpha = 0.78f),
                            modifier = Modifier.size(width = 10.dp, height = 14.dp)
                        )
                    }
                }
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

                // Inline sentence: "Stock passes [all ▾] of the below filters"
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "Stock passes",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        softWrap = false
                    )
                    Box {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = modeColor.copy(alpha = 0.14f),
                            border = BorderStroke(0.8.dp, modeColor.copy(alpha = 0.5f)),
                            modifier = Modifier
                                .height(24.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .clickable { showModeMenu = true }
                                .testTag("ast_group_mode_${node.id}")
                        ) {
                            Row(
                                modifier = Modifier.padding(start = 7.dp, end = 3.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = joinLabel,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.Bold
                                    ),
                                    color = modeColor,
                                    maxLines = 1,
                                    softWrap = false
                                )
                                Icon(
                                    imageVector = Icons.Rounded.ArrowDropDown,
                                    contentDescription = "Change match mode",
                                    tint = modeColor,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                        DropdownMenu(
                            expanded = showModeMenu,
                            onDismissRequest = { showModeMenu = false },
                            modifier = Modifier.heightIn(max = 320.dp)
                        ) {
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = "all",
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = if (node.matchMode == AstMatchMode.ALL) FontWeight.Bold else FontWeight.Normal,
                                        color = if (node.matchMode == AstMatchMode.ALL) modeColor else MaterialTheme.colorScheme.onSurface
                                    )
                                },
                                onClick = {
                                    showModeMenu = false
                                    applySelfUpdate { it.copy(matchMode = AstMatchMode.ALL, minMatches = 1) }
                                }
                            )
                            (1..dynamicMaxN).forEach { n ->
                                val isSel = (n == 1 && node.matchMode == AstMatchMode.ANY) ||
                                    (node.matchMode == AstMatchMode.AT_LEAST_N && clampedN == n)
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = "any $n",
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = if (isSel) FontWeight.Bold else FontWeight.Normal,
                                            color = if (isSel) modeColor else MaterialTheme.colorScheme.onSurface
                                        )
                                    },
                                    onClick = {
                                        showModeMenu = false
                                        applySelfUpdate { current ->
                                            if (n == 1) {
                                                current.copy(matchMode = AstMatchMode.ANY, minMatches = 1)
                                            } else {
                                                current.copy(matchMode = AstMatchMode.AT_LEAST_N, minMatches = n)
                                            }
                                        }
                                    }
                                )
                            }
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = "none",
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = if (node.matchMode == AstMatchMode.NONE) FontWeight.Bold else FontWeight.Normal,
                                        color = if (node.matchMode == AstMatchMode.NONE) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                                    )
                                },
                                onClick = {
                                    showModeMenu = false
                                    applySelfUpdate { it.copy(matchMode = AstMatchMode.NONE, minMatches = 1) }
                                }
                            )
                        }
                    }
                    Text(
                        text = "of the below filters",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        softWrap = false
                    )
                }

                // Trailing group icons: Copy, Duplicate, Enable/Disable (⏻), Delete (NO comments icon)
                CompactActionIcon(
                    icon = Icons.Rounded.FileCopy,
                    contentDescription = "Copy group",
                    tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
                    onClick = { onCopy(node) },
                    testTag = "ast_group_copy_${node.id}"
                )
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
                    icon = Icons.Rounded.PowerSettingsNew,
                    contentDescription = if (node.isActive) "Disable group" else "Enable group",
                    tint = if (node.isActive) marketColors.gain else marketColors.subtleText,
                    onClick = { applySelfUpdate { it.copy(isActive = !it.isActive) } },
                    testTag = "ast_group_toggle_${node.id}"
                )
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
                        if (isDropTargetGroup && dragState?.hoveredInsertIndex == childIndex) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = if (isRoot) 4.dp else 14.dp, end = 4.dp)
                                    .height(2.5.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(MaterialTheme.colorScheme.primary)
                            )
                        }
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
                                    onAddSavedScan = onAddSavedScan,
                                    onEditRule = onEditRule,
                                    onPickRuleOperand = onPickRuleOperand,
                                    onUpdateRule = onUpdateRule,
                                    onDuplicateRule = onDuplicateRule,
                                    onDeleteRule = onDeleteRule,
                                    onToggleRuleEnabled = onToggleRuleEnabled,
                                    onUpdateLegacyInstance = onUpdateLegacyInstance,
                                    expandedLegacyIds = expandedLegacyIds,
                                    onSetLegacyExpanded = onSetLegacyExpanded,
                                    onRenameGroup = onRenameGroup,
                                    isRoot = false,
                                    dragState = dragState,
                                    parentGroupId = node.id,
                                    indexInParent = childIndex,
                                    onMoveNode = onMoveNode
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
                                        onUpdateSectionConfig = { transform -> onUpdateLegacyInstance(child.id, transform) },
                                        dragState = dragState,
                                        parentGroupId = node.id,
                                        indexInParent = childIndex,
                                        onMoveNode = onMoveNode
                                    )
                                } else {
                                    CompactAstRuleRow(
                                        rule = child,
                                        depth = depth + 1,
                                        onPickOperand = { isRight -> onPickRuleOperand(node.id, child, isRight) },
                                        onUpdateRule = { transform -> onUpdateRule(child.id, transform) },
                                        onDuplicate = { onDuplicateRule(child.id) },
                                        onCopy = { onCopy(child) },
                                        onToggleEnabled = { checked -> onToggleRuleEnabled(child.id, checked) },
                                        onDelete = { onDeleteRule(child.id) },
                                        dragState = dragState,
                                        parentGroupId = node.id,
                                        indexInParent = childIndex,
                                        onMoveNode = onMoveNode
                                    )
                                }
                            }
                        }
                    }
                }
                if (isDropTargetGroup && dragState != null && dragState.hoveredInsertIndex >= node.children.size) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = if (isRoot) 4.dp else 14.dp, end = 4.dp)
                            .height(2.5.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(MaterialTheme.colorScheme.primary)
                    )
                }

                // Bottom Chartink-style [ + ] (menu: Add Filter, Add Group, Add Saved Scan) & [ Paste ] bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = if (isRoot) 2.dp else 14.dp, top = 4.dp, bottom = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.primary,
                            onClick = { showAddMenu = true },
                            modifier = Modifier
                                .height(30.dp)
                                .testTag("ast_group_add_menu_${node.id}")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Add,
                                    contentDescription = "Add filter, group, or saved scan",
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                        DropdownMenu(
                            expanded = showAddMenu,
                            onDismissRequest = { showAddMenu = false }
                        ) {
                            DropdownMenuItem(
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.FilterList,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                },
                                text = { Text("Add Filter", style = MaterialTheme.typography.bodySmall) },
                                onClick = {
                                    showAddMenu = false
                                    onAddFilter(node.id)
                                }
                            )
                            DropdownMenuItem(
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.CreateNewFolder,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                },
                                text = { Text("Add Group", style = MaterialTheme.typography.bodySmall) },
                                onClick = {
                                    showAddMenu = false
                                    onAddSubGroup(node.id)
                                }
                            )
                            DropdownMenuItem(
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.BookmarkAdd,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                },
                                text = { Text("Add Saved Scan", style = MaterialTheme.typography.bodySmall) },
                                onClick = {
                                    showAddMenu = false
                                    onAddSavedScan(node.id)
                                }
                            )
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = if (hasClipboard) {
                            MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.85f)
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                        },
                        border = BorderStroke(
                            0.75.dp,
                            if (hasClipboard) MaterialTheme.colorScheme.primary.copy(alpha = 0.45f) else marketColors.cardBorder.copy(alpha = 0.65f)
                        ),
                        onClick = { onPaste(node.id) },
                        enabled = true,
                        modifier = Modifier
                            .height(30.dp)
                            .alpha(if (hasClipboard) 1f else 0.78f)
                            .testTag("ast_group_paste_${node.id}")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ContentPaste,
                                contentDescription = "Paste copied filters or groups from clipboard",
                                tint = if (hasClipboard) MaterialTheme.colorScheme.primary else marketColors.subtleText,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "Paste",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.SemiBold
                                ),
                                color = if (hasClipboard) MaterialTheme.colorScheme.primary else marketColors.subtleText,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactAstRuleRow(
    rule: ScreenerNode.Rule,
    depth: Int,
    onPickOperand: (isRight: Boolean) -> Unit,
    onUpdateRule: ((ScreenerNode.Rule) -> ScreenerNode.Rule) -> Unit,
    onDuplicate: () -> Unit,
    onCopy: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit,
    onDelete: () -> Unit,
    dragState: AstDragState? = null,
    parentGroupId: String? = null,
    indexInParent: Int = 0,
    onMoveNode: ((nodeId: String, targetGroupId: String, targetIndex: Int) -> Unit)? = null
) {
    val marketColors = LocalMarketColors.current
    val haptic = LocalHapticFeedback.current
    val latestRule by rememberUpdatedState(rule)
    val latestOnMoveNode by rememberUpdatedState(onMoveNode)
    val isDraggingSelf = dragState?.draggingNodeId == rule.id
    val guideColor = marketColors.cardBorder.copy(alpha = 0.55f)
    var showOpMenu by remember(rule.id) { mutableStateOf(false) }
    var showLeftTfMenu by remember(rule.id) { mutableStateOf(false) }
    var showRightTfMenu by remember(rule.id) { mutableStateOf(false) }

    Surface(
        shape = RoundedCornerShape(7.dp),
        color = if (isDraggingSelf) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f) else MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = if (isDraggingSelf) 1.5.dp else 0.75.dp,
            color = if (isDraggingSelf) MaterialTheme.colorScheme.primary else marketColors.cardBorder.copy(alpha = 0.6f)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .zIndex(if (isDraggingSelf) 10f else 0f)
            .graphicsLayer {
                if (isDraggingSelf && dragState != null) {
                    translationY = dragState.dragDeltaY
                }
            }
            .onGloballyPositioned { coords ->
                if (dragState != null && parentGroupId != null) {
                    dragState.registerChildBounds(rule.id, parentGroupId, indexInParent, coords.boundsInRoot())
                }
            }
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
            .heightIn(min = 36.dp)
            .alpha(if (isDraggingSelf) 0.9f else if (rule.isActive) 1f else 0.45f)
            .testTag("ast_rule_row_${rule.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            if (dragState != null && onMoveNode != null) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(width = 20.dp, height = 28.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .pointerInput(rule.id) {
                            detectDragGestures(
                                onDragStart = {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    dragState.startDrag(latestRule)
                                },
                                onDrag = { change, dragAmount ->
                                    change.consume()
                                    dragState.updateDragBy(dragAmount.y)
                                },
                                onDragEnd = {
                                    val moveCb = latestOnMoveNode
                                    if (moveCb != null) {
                                        dragState.finishDrag(moveCb)
                                    } else {
                                        dragState.clear()
                                    }
                                },
                                onDragCancel = {
                                    dragState.clear()
                                }
                            )
                        }
                        .testTag("ast_rule_drag_${rule.id}")
                ) {
                    SixDotDragHandle(
                        tint = if (isDraggingSelf) MaterialTheme.colorScheme.primary else marketColors.subtleText.copy(alpha = 0.72f),
                        modifier = Modifier.size(width = 10.dp, height = 14.dp)
                    )
                }
            }
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                // Left operand inline tokens
                InlineOperandTokens(
                    operand = rule.left,
                    tfMenuExpanded = showLeftTfMenu,
                    onToggleTfMenu = { showLeftTfMenu = it },
                    onUpdateTimeframeOffset = { tf, off ->
                        onUpdateRule { cur ->
                            val nextLeft = when (val l = cur.left) {
                                is Operand.Indicator -> l.copy(timeframe = tf, offset = off)
                                is Operand.CustomFormula -> l.copy(timeframe = tf)
                                else -> l
                            }
                            cur.copy(left = nextLeft)
                        }
                    },
                    onClickAttribute = { onPickOperand(false) },
                    testTagPrefix = "ast_rule_l_${rule.id}"
                )

                // Operator token
                Box {
                    Surface(
                        shape = RoundedCornerShape(5.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
                        modifier = Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .clickable { showOpMenu = true }
                            .testTag("ast_rule_op_${rule.id}")
                    ) {
                        Text(
                            text = rule.operator.symbol,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                        )
                    }
                    ChartinkOperatorMenu(
                        expanded = showOpMenu,
                        currentOperator = rule.operator,
                        onDismiss = { showOpMenu = false },
                        onSelectComparison = { nextOp ->
                            onUpdateRule { it.copy(operator = nextOp) }
                        },
                        onSelectArithmetic = { arithSym ->
                            onUpdateRule { cur ->
                                val baseExpr = when (val l = cur.left) {
                                    is Operand.Indicator -> l.key
                                    is Operand.CustomFormula -> "(${l.expression})"
                                    is Operand.Constant -> com.example.domain.model.formatAstNumber(l.value)
                                    is Operand.TextValue -> "close"
                                }
                                val baseTf = when (val l = cur.left) {
                                    is Operand.Indicator -> l.timeframe
                                    is Operand.CustomFormula -> l.timeframe
                                    else -> AstTimeframe.DAILY
                                }
                                val baseLabel = cur.left.displayText(includeTimeframe = false)
                                val defaultRhs = if (arithSym == "*" || arithSym == "/") "1" else "0"
                                cur.copy(
                                    left = Operand.CustomFormula(
                                        id = com.example.domain.model.ScreenerAstTree.nextId("fx"),
                                        displayName = "$baseLabel $arithSym $defaultRhs",
                                        timeframe = baseTf,
                                        expression = "($baseExpr $arithSym $defaultRhs)"
                                    )
                                )
                            }
                            onPickOperand(false)
                        },
                        onRemoveAllOnRight = {
                            onUpdateRule { cur -> cur.copy(right = Operand.Constant(0.0)) }
                        }
                    )
                }

                // Right operand inline tokens
                InlineOperandTokens(
                    operand = rule.right,
                    tfMenuExpanded = showRightTfMenu,
                    onToggleTfMenu = { showRightTfMenu = it },
                    onUpdateTimeframeOffset = { tf, off ->
                        onUpdateRule { cur ->
                            val nextRight = when (val r = cur.right) {
                                is Operand.Indicator -> r.copy(timeframe = tf, offset = off)
                                is Operand.CustomFormula -> r.copy(timeframe = tf)
                                else -> r
                            }
                            cur.copy(right = nextRight)
                        }
                    },
                    onClickAttribute = { onPickOperand(true) },
                    testTagPrefix = "ast_rule_r_${rule.id}"
                )
            }

            // Trailing rule icons: Copy, Duplicate, Enable/Disable (⏻), Delete (NO comments icon)
            CompactActionIcon(
                icon = Icons.Rounded.FileCopy,
                contentDescription = "Copy rule",
                tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
                onClick = onCopy,
                testTag = "ast_rule_copy_${rule.id}"
            )
            CompactActionIcon(
                icon = Icons.Rounded.ContentCopy,
                contentDescription = "Duplicate rule",
                tint = Color(0xFFE67E22),
                onClick = onDuplicate,
                testTag = "ast_rule_duplicate_${rule.id}"
            )
            CompactActionIcon(
                icon = Icons.Rounded.PowerSettingsNew,
                contentDescription = if (rule.isActive) "Disable rule" else "Enable rule",
                tint = if (rule.isActive) marketColors.gain else marketColors.subtleText,
                onClick = { onToggleEnabled(!rule.isActive) },
                testTag = "ast_rule_toggle_${rule.id}"
            )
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
private fun InlineOperandTokens(
    operand: Operand,
    tfMenuExpanded: Boolean,
    onToggleTfMenu: (Boolean) -> Unit,
    onUpdateTimeframeOffset: (AstTimeframe, Int) -> Unit,
    onClickAttribute: () -> Unit,
    testTagPrefix: String
) {
    val tokenColor = MaterialTheme.colorScheme.primary
    val marketColors = LocalMarketColors.current

    when (operand) {
        is Operand.Constant -> {
            Surface(
                shape = RoundedCornerShape(5.dp),
                color = tokenColor.copy(alpha = 0.12f),
                border = BorderStroke(0.75.dp, tokenColor.copy(alpha = 0.4f)),
                modifier = Modifier
                    .clip(RoundedCornerShape(5.dp))
                    .clickable(onClick = onClickAttribute)
                    .testTag("${testTagPrefix}_const")
            ) {
                Text(
                    text = operand.displayText(includeTimeframe = false),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    color = tokenColor,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                )
            }
        }
        is Operand.TextValue -> {
            Surface(
                shape = RoundedCornerShape(5.dp),
                color = tokenColor.copy(alpha = 0.12f),
                border = BorderStroke(0.75.dp, tokenColor.copy(alpha = 0.4f)),
                modifier = Modifier
                    .clip(RoundedCornerShape(5.dp))
                    .clickable(onClick = onClickAttribute)
                    .testTag("${testTagPrefix}_text")
            ) {
                Text(
                    text = operand.displayText(includeTimeframe = false),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    color = tokenColor,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                )
            }
        }
        is Operand.Indicator -> {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Box {
                    val tfText = if (operand.timeframe != AstTimeframe.LATEST && operand.offset > 0) {
                        "${operand.timeframe.label}(-${operand.offset})"
                    } else {
                        operand.timeframe.label
                    }
                    Surface(
                        shape = RoundedCornerShape(5.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        modifier = Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .clickable { onToggleTfMenu(true) }
                            .testTag("${testTagPrefix}_tf")
                    ) {
                        Text(
                            text = tfText,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Medium
                            ),
                            color = marketColors.subtleText,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 3.dp)
                        )
                    }
                    ChartinkTimeframeOffsetMenu(
                        expanded = tfMenuExpanded,
                        currentTimeframe = operand.timeframe,
                        currentOffset = operand.offset,
                        onDismiss = { onToggleTfMenu(false) },
                        onSelect = onUpdateTimeframeOffset
                    )
                }
                Surface(
                    shape = RoundedCornerShape(5.dp),
                    color = tokenColor.copy(alpha = 0.12f),
                    modifier = Modifier
                        .clip(RoundedCornerShape(5.dp))
                        .clickable(onClick = onClickAttribute)
                        .testTag("${testTagPrefix}_attr")
                ) {
                    Text(
                        text = operand.displayText(includeTimeframe = false),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        color = tokenColor,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                    )
                }
            }
        }
        is Operand.CustomFormula -> {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Box {
                    Surface(
                        shape = RoundedCornerShape(5.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        modifier = Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .clickable { onToggleTfMenu(true) }
                            .testTag("${testTagPrefix}_tf")
                    ) {
                        Text(
                            text = operand.timeframe.label,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = marketColors.subtleText,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 3.dp)
                        )
                    }
                    ChartinkTimeframeOffsetMenu(
                        expanded = tfMenuExpanded,
                        currentTimeframe = operand.timeframe,
                        currentOffset = 0,
                        onDismiss = { onToggleTfMenu(false) },
                        onSelect = { tf, _ -> onUpdateTimeframeOffset(tf, 0) }
                    )
                }
                Surface(
                    shape = RoundedCornerShape(5.dp),
                    color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f),
                    modifier = Modifier
                        .clip(RoundedCornerShape(5.dp))
                        .clickable(onClick = onClickAttribute)
                        .testTag("${testTagPrefix}_formula")
                ) {
                    Text(
                        text = operand.displayName,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        color = MaterialTheme.colorScheme.tertiary,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                    )
                }
            }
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
        is Operand.TextValue -> {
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
                    color = MaterialTheme.colorScheme.primary,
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
                    val offsetText = if (operand.offset <= 0) "(0)" else "(-${operand.offset})"
                    Text(
                        text = offsetText,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium
                        ),
                        color = LocalMarketColors.current.subtleText,
                        maxLines = 1,
                        softWrap = false
                    )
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
    onUpdateSectionConfig: ((ScreenerConditionConfig) -> ScreenerConditionConfig) -> Unit,
    dragState: AstDragState? = null,
    parentGroupId: String? = null,
    indexInParent: Int = 0,
    onMoveNode: ((nodeId: String, targetGroupId: String, targetIndex: Int) -> Unit)? = null
) {
    val marketColors = LocalMarketColors.current
    val haptic = LocalHapticFeedback.current
    val latestRule by rememberUpdatedState(rule)
    val latestOnMoveNode by rememberUpdatedState(onMoveNode)
    val isDraggingSelf = dragState?.draggingNodeId == rule.id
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
            .zIndex(if (isDraggingSelf) 10f else 0f)
            .graphicsLayer {
                if (isDraggingSelf && dragState != null) {
                    translationY = dragState.dragDeltaY
                }
            }
            .onGloballyPositioned { coords ->
                if (dragState != null && parentGroupId != null) {
                    dragState.registerChildBounds(rule.id, parentGroupId, indexInParent, coords.boundsInRoot())
                }
            }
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
                color = if (isDraggingSelf) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f) else MaterialTheme.colorScheme.surface,
                border = BorderStroke(
                    width = if (isDraggingSelf) 1.5.dp else 0.7.dp,
                    color = if (isDraggingSelf) MaterialTheme.colorScheme.primary else marketColors.cardBorder.copy(alpha = 0.55f)
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 32.dp)
                    .alpha(if (isDraggingSelf) 0.9f else if (rule.isActive) 1f else 0.48f)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onToggleExpanded)
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    if (dragState != null && onMoveNode != null) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(width = 20.dp, height = 26.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .pointerInput(rule.id) {
                                    detectDragGestures(
                                        onDragStart = {
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            dragState.startDrag(latestRule)
                                        },
                                        onDrag = { change, dragAmount ->
                                            change.consume()
                                            dragState.updateDragBy(dragAmount.y)
                                        },
                                        onDragEnd = {
                                            val moveCb = latestOnMoveNode
                                            if (moveCb != null) {
                                                dragState.finishDrag(moveCb)
                                            } else {
                                                dragState.clear()
                                            }
                                        },
                                        onDragCancel = {
                                            dragState.clear()
                                        }
                                    )
                                }
                                .testTag("ast_rule_drag_${rule.id}")
                        ) {
                            SixDotDragHandle(
                                tint = if (isDraggingSelf) MaterialTheme.colorScheme.primary else marketColors.subtleText.copy(alpha = 0.72f),
                                modifier = Modifier.size(width = 10.dp, height = 14.dp)
                            )
                        }
                    }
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
                        icon = Icons.Rounded.FileCopy,
                        contentDescription = "Copy rule",
                        tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
                        onClick = onCopy,
                        testTag = "ast_rule_copy_${rule.id}"
                    )
                    CompactActionIcon(
                        icon = Icons.Rounded.ContentCopy,
                        contentDescription = "Duplicate rule",
                        tint = Color(0xFFE67E22),
                        onClick = onDuplicate,
                        testTag = "ast_rule_duplicate_${rule.id}"
                    )
                    CompactActionIcon(
                        icon = Icons.Rounded.PowerSettingsNew,
                        contentDescription = if (rule.isActive) "Disable rule" else "Enable rule",
                        tint = if (rule.isActive) marketColors.gain else marketColors.subtleText,
                        onClick = { onToggleEnabled(!rule.isActive) },
                        testTag = "ast_rule_toggle_${rule.id}"
                    )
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
private fun SixDotDragHandle(
    tint: Color,
    modifier: Modifier = Modifier
) {
    androidx.compose.foundation.Canvas(modifier = modifier) {
        val radius = size.minDimension * 0.12f
        val xLeft = size.width * 0.30f
        val xRight = size.width * 0.70f
        val yTop = size.height * 0.18f
        val yMid = size.height * 0.50f
        val yBot = size.height * 0.82f
        drawCircle(color = tint, radius = radius, center = Offset(xLeft, yTop))
        drawCircle(color = tint, radius = radius, center = Offset(xRight, yTop))
        drawCircle(color = tint, radius = radius, center = Offset(xLeft, yMid))
        drawCircle(color = tint, radius = radius, center = Offset(xRight, yMid))
        drawCircle(color = tint, radius = radius, center = Offset(xLeft, yBot))
        drawCircle(color = tint, radius = radius, center = Offset(xRight, yBot))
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
