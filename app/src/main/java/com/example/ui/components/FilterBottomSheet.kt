package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.domain.model.AstMatchMode
import com.example.domain.model.AstTimeframe
import com.example.domain.model.CompareOp
import com.example.domain.model.ConditionLogic
import com.example.domain.model.ConditionMatchMode
import com.example.domain.model.MarginFilterMetric
import com.example.domain.model.MarginScoreConditionRule
import com.example.domain.model.Operand
import com.example.domain.model.PdfComparisonOperator
import com.example.domain.model.ReturnPeriod
import com.example.domain.model.ReturnPeriodConditionRule
import com.example.domain.model.RuleComparisonOperator
import com.example.domain.model.SavedScreener
import com.example.domain.model.ScreenerAstClipboard
import com.example.domain.model.ScreenerAstMigration
import com.example.domain.model.ScreenerAstTree
import com.example.domain.model.ScreenerConditionConfig
import com.example.domain.model.ScreenerConditionInstance
import com.example.domain.model.ScreenerConditionType
import com.example.domain.model.ScreenerFilterGroup
import com.example.domain.model.ScreenerMetricCatalog
import com.example.domain.model.ScreenerNode
import com.example.domain.model.ShareholdingQoqConditionRule
import com.example.domain.model.ShareholdingQoqMetric
import com.example.domain.model.createDefaultConditionInstance
import com.example.domain.model.defaultDown52WHighRules
import com.example.domain.model.defaultDynamicIndicatorRules
import com.example.domain.model.defaultMarginScoreRules
import com.example.domain.model.defaultMarketCapRules
import com.example.domain.model.defaultReturnPeriodRules
import com.example.domain.model.defaultShareholdingQoqRules
import com.example.domain.model.defaultUnifiedScoreGateRules
import com.example.domain.model.defaultUp52WLowRules
import com.example.domain.model.defaultVolumeSmaConditionRules
import com.example.domain.model.inlineUnifiedScoreMetric
import com.example.ui.theme.LocalMarketColors
import java.util.Locale
import kotlin.math.abs

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun FilterBottomSheet(
    conditionConfig: ScreenerConditionConfig,
    activeScreenerName: String,
    isCustomScreener: Boolean,
    availableSectors: List<String> = emptyList(),
    onDismiss: () -> Unit,
    onUpdateConditionConfig: ((ScreenerConditionConfig) -> ScreenerConditionConfig) -> Unit,
    onResetDefault: () -> Unit,
    onSaveCurrent: (editedName: String?) -> Unit,
    onSaveAsNew: () -> Unit,
    onDeleteCustom: (() -> Unit)? = null,
    isAlertEnabled: Boolean = false,
    onToggleAlert: ((Boolean) -> Unit)? = null,
    isQualityFundamental: Boolean = false,
    isSystemMaster: Boolean = false,
    autoAddSubScreenerOnOpen: Boolean = false,
    onConsumedAutoAddSubScreener: () -> Unit = {},
    savedScreeners: List<SavedScreener> = emptyList(),
    onRunScan: (() -> Unit)? = null
) {
    var editedName by remember(activeScreenerName, isCustomScreener) {
        mutableStateOf(activeScreenerName)
    }
    var addConditionTargetGroupId by remember { mutableStateOf<String?>(null) }
    var addFormulaTargetGroupId by remember { mutableStateOf<String?>(null) }
    var addSavedScanTargetGroupId by remember { mutableStateOf<String?>(null) }
    var editingAstRuleTarget by remember { mutableStateOf<Pair<String, ScreenerNode.Rule>?>(null) }
    var pickingOperandTarget by remember { mutableStateOf<Triple<String, ScreenerNode.Rule, Boolean>?>(null) }
    var renameTargetGroup by remember { mutableStateOf<ScreenerFilterGroup?>(null) }
    var renameTargetAstGroup by remember { mutableStateOf<ScreenerNode.Group?>(null) }
    var expandedByInstanceId by remember { mutableStateOf<Map<String, Boolean>>(emptyMap()) }
    val clipboardRaw by ScreenerAstClipboard.serializedNode.collectAsStateWithLifecycle()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val focusManager = LocalFocusManager.current
    val marketColors = LocalMarketColors.current

    val effectiveRoot = remember(conditionConfig) {
        conditionConfig.toEffectiveRootNode()
    }

    fun updateRootNode(transform: (ScreenerNode.Group) -> ScreenerNode.Group) {
        onUpdateConditionConfig { cfg ->
            val currentRoot = cfg.toEffectiveRootNode()
            val nextRoot = transform(currentRoot)
            val legacySnapshot = ScreenerAstTree.toLegacyFilterGroupsSnapshot(nextRoot)
            val nextJoin = if (nextRoot.matchMode == AstMatchMode.ANY) ConditionLogic.OR else ConditionLogic.AND
            cfg.copy(
                isCustomized = true,
                groupJoinMode = nextJoin,
                filterGroups = legacySnapshot,
                rootNode = nextRoot
            )
        }
    }

    LaunchedEffect(autoAddSubScreenerOnOpen) {
        if (autoAddSubScreenerOnOpen) {
            val newGroupId = ScreenerAstTree.nextId("grp")
            updateRootNode { root ->
                val nextIndex = root.children.count { it is ScreenerNode.Group } + 1
                ScreenerAstTree.insertChildInGroup(
                    root = root,
                    targetGroupId = root.id,
                    newChild = ScreenerNode.Group(
                        id = newGroupId,
                        label = "Sub-Screener $nextIndex",
                        matchMode = AstMatchMode.ALL,
                        minMatches = 1,
                        isActive = true,
                        isExpanded = true,
                        children = emptyList()
                    )
                )
            }
            addConditionTargetGroupId = newGroupId
            onConsumedAutoAddSubScreener()
        }
    }

    ModalBottomSheet(
        onDismissRequest = {
            focusManager.clearFocus(force = true)
            onDismiss()
        },
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.92f)
                .navigationBarsPadding()
                .imePadding()
        ) {
            // Pinned Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Edit \"$activeScreenerName\"",
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (onDeleteCustom != null && !isSystemMaster) {
                    IconButton(
                        onClick = {
                            focusManager.clearFocus(force = true)
                            onDeleteCustom()
                            onDismiss()
                        },
                        modifier = Modifier.testTag("sheet_delete_screener_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = "Delete screener",
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                }
                TextButton(
                    onClick = {
                        focusManager.clearFocus(force = true)
                        onResetDefault()
                    },
                    modifier = Modifier.testTag("reset_filters_button")
                ) {
                    Text(if (isSystemMaster || isQualityFundamental) "Reset to Default" else "Reset")
                }
            }

            val totalGroups = remember(effectiveRoot) { ScreenerAstTree.countAllGroups(effectiveRoot) }
            val totalRules = remember(effectiveRoot) { ScreenerAstTree.countAllRules(effectiveRoot) }
            val allSubGroupsExpanded = remember(effectiveRoot) {
                ScreenerAstTree.areAllSubGroupsExpanded(effectiveRoot)
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "$totalGroups groups • $totalRules conditions",
                        style = MaterialTheme.typography.labelSmall,
                        color = marketColors.subtleText
                    )
                    EditorTotalScoreBadge()
                }
                TextButton(
                    onClick = {
                        val nextState = !allSubGroupsExpanded
                        updateRootNode { ScreenerAstTree.setAllExpanded(it, nextState) }
                        if (!nextState) {
                            expandedByInstanceId = emptyMap()
                        }
                    },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    modifier = Modifier.testTag("toggle_expand_all_conditions_button")
                ) {
                    Icon(
                        imageVector = if (allSubGroupsExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = if (allSubGroupsExpanded) "Collapse All" else "Expand All",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            HorizontalDivider(color = marketColors.cardBorder.copy(alpha = 0.6f))

            // Vertically stacked LazyColumn with unique keys — prevents overlapping condition cards
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .testTag("condition_builder_list"),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item(key = "screener_name_input") {
                    OutlinedTextField(
                        value = editedName,
                        onValueChange = { editedName = it },
                        label = { Text("Screener Name") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("edit_screener_name_input")
                    )
                }

                if (!isSystemMaster && onToggleAlert != null) {
                    item(key = "screener_alert_card") {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (isAlertEnabled) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                            },
                            border = BorderStroke(
                                1.dp,
                                if (isAlertEnabled) MaterialTheme.colorScheme.primary else marketColors.cardBorder
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("filter_sheet_set_alert_card")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    modifier = Modifier.weight(1f),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = if (isAlertEnabled) {
                                            Icons.Rounded.NotificationsActive
                                        } else {
                                            Icons.Rounded.NotificationsNone
                                        },
                                        contentDescription = null,
                                        tint = if (isAlertEnabled) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            marketColors.subtleText
                                        },
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Column {
                                        Text(
                                            text = if (isAlertEnabled) "Alert Alarm (ON)" else "Alert Alarm (OFF)",
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = "Sound & push alert when stocks match during live market hours",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = marketColors.subtleText
                                        )
                                    }
                                }
                                Switch(
                                    checked = isAlertEnabled,
                                    onCheckedChange = onToggleAlert,
                                    modifier = Modifier.testTag("filter_sheet_set_alert_switch")
                                )
                            }
                        }
                    }
                }

                item(key = "ast_root_tree") {
                    FilterGroupNode(
                        node = effectiveRoot,
                        depth = 0,
                        hasClipboard = !clipboardRaw.isNullOrBlank(),
                        onUpdate = { nextRoot -> updateRootNode { nextRoot } },
                        onUpdateGroupById = { targetGroupId, transformGroup ->
                            updateRootNode { root ->
                                ScreenerAstTree.updateGroupById(root, targetGroupId, transformGroup)
                            }
                        },
                        onDuplicateGroupById = { targetGroupId ->
                            updateRootNode { root ->
                                ScreenerAstTree.duplicateChildById(root, targetGroupId)
                            }
                        },
                        onDeleteGroupById = { targetGroupId ->
                            updateRootNode { root ->
                                ScreenerAstTree.deleteChildById(root, targetGroupId)
                            }
                        },
                        onCopy = { node -> ScreenerAstClipboard.copy(node) },
                        onPaste = { targetGroupId ->
                            ScreenerAstClipboard.pasteClone()?.let { clone ->
                                updateRootNode { root ->
                                    ScreenerAstTree.insertChildInGroup(root, targetGroupId, clone)
                                }
                            }
                        },
                        onAddFilter = { targetGroupId ->
                            focusManager.clearFocus(force = true)
                            val newRule = ScreenerNode.Rule(
                                id = ScreenerAstTree.nextId("rule"),
                                isActive = true,
                                left = Operand.Indicator(
                                    timeframe = AstTimeframe.DAILY,
                                    offset = 0,
                                    key = "close"
                                ),
                                operator = CompareOp.GT,
                                right = Operand.Indicator(
                                    timeframe = AstTimeframe.DAILY,
                                    offset = 0,
                                    key = "high"
                                )
                            )
                            updateRootNode { root ->
                                ScreenerAstTree.insertChildInGroup(root, targetGroupId, newRule)
                            }
                            pickingOperandTarget = Triple(targetGroupId, newRule, false)
                        },
                        onAddFormula = { targetGroupId ->
                            focusManager.clearFocus(force = true)
                            addFormulaTargetGroupId = targetGroupId
                        },
                        onAddSavedScan = { targetGroupId ->
                            focusManager.clearFocus(force = true)
                            addSavedScanTargetGroupId = targetGroupId
                        },
                        onAddSubGroup = { targetGroupId ->
                            focusManager.clearFocus(force = true)
                            val newSub = ScreenerNode.Group(
                                id = ScreenerAstTree.nextId("grp"),
                                label = "Sub-group",
                                matchMode = AstMatchMode.ALL,
                                minMatches = 1,
                                isActive = true,
                                isExpanded = true,
                                children = emptyList()
                            )
                            updateRootNode { root ->
                                ScreenerAstTree.insertChildInGroup(root, targetGroupId, newSub)
                            }
                        },
                        onEditRule = { groupId, rule ->
                            focusManager.clearFocus(force = true)
                            editingAstRuleTarget = groupId to rule
                        },
                        onPickRuleOperand = { groupId, rule, isRight ->
                            focusManager.clearFocus(force = true)
                            pickingOperandTarget = Triple(groupId, rule, isRight)
                        },
                        onUpdateRule = { ruleId, transform ->
                            updateRootNode { root ->
                                ScreenerAstTree.updateNodeById(root, ruleId) { node ->
                                    if (node is ScreenerNode.Rule) transform(node) else node
                                }
                            }
                        },
                        onDuplicateRule = { ruleId ->
                            updateRootNode { root ->
                                ScreenerAstTree.duplicateChildById(root, ruleId)
                            }
                        },
                        onDeleteRule = { ruleId ->
                            updateRootNode { root ->
                                ScreenerAstTree.deleteChildById(root, ruleId)
                            }
                        },
                        onToggleRuleEnabled = { ruleId, enabled ->
                            updateRootNode { root ->
                                ScreenerAstTree.updateNodeById(root, ruleId) { node ->
                                    if (node is ScreenerNode.Rule) {
                                        val updatedLegacy = node.legacyInstance?.let { inst ->
                                            toggleConditionInstanceEnabled(inst, enabled)
                                        }
                                        node.copy(isActive = enabled, legacyInstance = updatedLegacy)
                                    } else node
                                }
                            }
                        },
                        onUpdateLegacyInstance = { ruleId, transformSection ->
                            updateRootNode { root ->
                                ScreenerAstTree.updateNodeById(root, ruleId) { node ->
                                    if (node is ScreenerNode.Rule && node.legacyInstance != null) {
                                        val updatedSec = transformSection(node.legacyInstance.toSectionConfig())
                                        node.copy(legacyInstance = node.legacyInstance.applySectionConfig(updatedSec))
                                    } else node
                                }
                            }
                        },
                        expandedLegacyIds = expandedByInstanceId,
                        onSetLegacyExpanded = { ruleId, isExp ->
                            expandedByInstanceId = expandedByInstanceId + (ruleId to isExp)
                        },
                        onRenameGroup = { group ->
                            renameTargetAstGroup = group
                        },
                        isRoot = true
                    )
                }
            }

            // Pinned Bottom Actions Bar (Run / Copy / Save as New / Save)
            HorizontalDivider(color = marketColors.cardBorder.copy(alpha = 0.6f))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = {
                        focusManager.clearFocus(force = true)
                        if (onRunScan != null) {
                            onRunScan()
                        } else {
                            onDismiss()
                        }
                    },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                    modifier = Modifier
                        .weight(0.9f)
                        .height(44.dp)
                        .testTag("sheet_run_scan_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(3.dp))
                    Text("Run", maxLines = 1, fontSize = 12.sp)
                }
                OutlinedButton(
                    onClick = {
                        focusManager.clearFocus(force = true)
                        ScreenerAstClipboard.copy(effectiveRoot)
                    },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier
                        .weight(0.85f)
                        .height(44.dp)
                        .testTag("sheet_copy_scan_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(modifier = Modifier.width(3.dp))
                    Text("Copy", maxLines = 1, fontSize = 12.sp)
                }
                OutlinedButton(
                    onClick = {
                        focusManager.clearFocus(force = true)
                        onSaveAsNew()
                    },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier
                        .weight(1.05f)
                        .height(44.dp)
                        .testTag("sheet_save_as_new_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.BookmarkAdd,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(modifier = Modifier.width(3.dp))
                    Text("New", maxLines = 1, fontSize = 12.sp)
                }
                Button(
                    onClick = {
                        focusManager.clearFocus(force = true)
                        onSaveCurrent(editedName)
                        onDismiss()
                    },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                    modifier = Modifier
                        .weight(0.95f)
                        .height(44.dp)
                        .testTag("sheet_save_screener_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Save,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(modifier = Modifier.width(3.dp))
                    Text("Save", maxLines = 1, fontSize = 12.sp)
                }
            }
        }
    }

    val targetGroupId = addConditionTargetGroupId
    if (targetGroupId != null) {
        AddConditionPickerDialog(
            onDismiss = { addConditionTargetGroupId = null },
            onSelectCondition = { type, multiTimeframe ->
                val newInstance = createDefaultConditionInstance(
                    type = type,
                    instanceId = nextRuleId("inst_${type.name.lowercase()}"),
                    enabled = true,
                    multiTimeframe = multiTimeframe
                )
                val newRule = ScreenerAstMigration.instanceToRule(newInstance)
                updateRootNode { root ->
                    ScreenerAstTree.insertChildInGroup(root, targetGroupId, newRule)
                }
                addConditionTargetGroupId = null
            },
            onSelectTemplate = { templateRule ->
                val newInstance = ScreenerConditionInstance(
                    instanceId = nextRuleId("inst_price_indicators"),
                    type = ScreenerConditionType.PRICE_INDICATORS,
                    enabled = true,
                    priceIndicatorsIncludeIncomplete = true,
                    priceIndicatorRules = listOf(templateRule)
                )
                val newRule = ScreenerAstMigration.instanceToRule(newInstance)
                updateRootNode { root ->
                    ScreenerAstTree.insertChildInGroup(root, targetGroupId, newRule)
                }
                addConditionTargetGroupId = null
            }
        )
    }

    val createFormulaTargetGroupId = addFormulaTargetGroupId
    val editAstTarget = editingAstRuleTarget
    if (createFormulaTargetGroupId != null || editAstTarget != null) {
        AstRuleEditorDialog(
            initialRule = editAstTarget?.second,
            onDismiss = {
                addFormulaTargetGroupId = null
                editingAstRuleTarget = null
            },
            onSave = { savedRule ->
                if (editAstTarget != null) {
                    updateRootNode { root ->
                        ScreenerAstTree.updateNodeById(root, editAstTarget.second.id) { savedRule }
                    }
                } else if (createFormulaTargetGroupId != null) {
                    updateRootNode { root ->
                        ScreenerAstTree.insertChildInGroup(root, createFormulaTargetGroupId, savedRule)
                    }
                }
                addFormulaTargetGroupId = null
                editingAstRuleTarget = null
            }
        )
    }

    val pickTarget = pickingOperandTarget
    if (pickTarget != null) {
        val (_, targetRule, isRight) = pickTarget
        val currentOperand = if (isRight) targetRule.right else targetRule.left
        val leftKey = (targetRule.left as? Operand.Indicator)?.key
        val allowTextValue = isRight && (leftKey == "symbol" || leftKey == "sector")
        ChartinkIndicatorPickerDialog(
            initialOperand = currentOperand,
            isRightOperand = isRight,
            allowTextValue = allowTextValue,
            onDismiss = { pickingOperandTarget = null },
            onSelectOperand = { selectedOperand ->
                updateRootNode { root ->
                    ScreenerAstTree.updateNodeById(root, targetRule.id) { node ->
                        if (node is ScreenerNode.Rule) {
                            if (isRight) {
                                node.copy(right = selectedOperand)
                            } else {
                                val nextKey = (selectedOperand as? Operand.Indicator)?.key
                                if (nextKey == "symbol" || nextKey == "sector") {
                                    val nextOp = if (node.operator == CompareOp.EQ || node.operator == CompareOp.NEQ) {
                                        node.operator
                                    } else {
                                        CompareOp.EQ
                                    }
                                    val nextRight = if (node.right is Operand.TextValue) {
                                        node.right
                                    } else {
                                        Operand.TextValue("")
                                    }
                                    node.copy(left = selectedOperand, operator = nextOp, right = nextRight)
                                } else {
                                    val nextRight = if (node.right is Operand.TextValue) {
                                        Operand.Constant(60.0)
                                    } else {
                                        node.right
                                    }
                                    node.copy(left = selectedOperand, right = nextRight)
                                }
                            }
                        } else node
                    }
                }
                pickingOperandTarget = null
            }
        )
    }

    val savedScanTargetGroupId = addSavedScanTargetGroupId
    if (savedScanTargetGroupId != null) {
        ChartinkSavedScanPickerDialog(
            savedScreeners = savedScreeners,
            onDismiss = { addSavedScanTargetGroupId = null },
            onSelectScan = { scan ->
                val clonedScanRoot = ScreenerAstTree.deepCloneWithNewIds(
                    scan.conditionConfig.toEffectiveRootNode()
                )
                val insertedGroup = if (clonedScanRoot is ScreenerNode.Group) {
                    clonedScanRoot.copy(
                        label = scan.name.ifBlank { clonedScanRoot.label },
                        isExpanded = false
                    )
                } else {
                    ScreenerNode.Group(
                        id = ScreenerAstTree.nextId("grp"),
                        label = scan.name.ifBlank { "Saved Scan" },
                        matchMode = AstMatchMode.ALL,
                        minMatches = 1,
                        isActive = true,
                        isExpanded = false,
                        children = listOf(clonedScanRoot)
                    )
                }
                updateRootNode { root ->
                    ScreenerAstTree.insertChildInGroup(root, savedScanTargetGroupId, insertedGroup)
                }
                addSavedScanTargetGroupId = null
            }
        )
    }

    val astGroupToRename = renameTargetAstGroup
    if (astGroupToRename != null) {
        var nameInput by remember(astGroupToRename.id) { mutableStateOf(astGroupToRename.label) }
        AlertDialog(
            onDismissRequest = { renameTargetAstGroup = null },
            title = { Text("Rename Group") },
            text = {
                OutlinedTextField(
                    value = nameInput,
                    onValueChange = { nameInput = it },
                    label = { Text("Group Name (e.g. Pullback, Breakout)") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("rename_group_input")
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val cleaned = nameInput.trim().take(48)
                        updateRootNode { root ->
                            ScreenerAstTree.updateGroupById(root, astGroupToRename.id) { g ->
                                g.copy(label = cleaned)
                            }
                        }
                        renameTargetAstGroup = null
                    },
                    modifier = Modifier.testTag("rename_group_confirm")
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { renameTargetAstGroup = null }) { Text("Cancel") }
            }
        )
    }
    @Suppress("UNUSED_VARIABLE")
    val unusedLegacyRename = renameTargetGroup
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FilterGroupBlockCard(
    groupIndex: Int,
    group: ScreenerFilterGroup,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    canDeleteGroup: Boolean,
    onToggleGroupEnabled: (Boolean) -> Unit,
    onRenameGroup: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onSelectMatchMode: (ConditionMatchMode) -> Unit,
    onChangeMinPassN: (Int) -> Unit,
    onDeleteGroup: () -> Unit,
    onOpenAddCondition: () -> Unit,
    onUpdateCondition: (String, (ScreenerConditionInstance) -> ScreenerConditionInstance) -> Unit,
    onRemoveCondition: (String) -> Unit,
    expandedByInstanceId: Map<String, Boolean>,
    onSetConditionExpanded: (String, Boolean) -> Unit
) {
    val marketColors = LocalMarketColors.current
    val enabledCount = group.conditions.count { it.enabled }
    val maxN = enabledCount.coerceAtLeast(1)
    val clampedN = group.minPassN.coerceIn(1, maxN)
    val isAnyNMode = group.matchMode == ConditionMatchMode.AT_LEAST_N || group.matchMode == ConditionMatchMode.ANY
    val isActiveGroup = group.enabled && enabledCount > 0

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (isActiveGroup) {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.28f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.14f)
        },
        border = BorderStroke(
            width = if (isActiveGroup) 1.25.dp else 1.dp,
            color = if (isActiveGroup) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
            } else {
                marketColors.cardBorder
            }
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("filter_group_card_${group.groupId}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Group Title Row with Rename, Reorder, Delete, and Enable/Disable Switch
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = buildString {
                            append("Group ${groupIndex + 1}")
                            if (group.title.isNotBlank()) {
                                append(" — ${group.title}")
                            }
                        },
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = if (isActiveGroup) MaterialTheme.colorScheme.primary else marketColors.subtleText,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!group.enabled) {
                        Text(
                            text = "Disabled — skipped during scan",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = marketColors.subtleText
                        )
                    } else if (!isActiveGroup) {
                        Text(
                            text = "Optional (0 active — toggle any condition below to activate)",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = marketColors.subtleText
                        )
                    }
                }
                Switch(
                    checked = group.enabled,
                    onCheckedChange = onToggleGroupEnabled,
                    modifier = Modifier.testTag("toggle_group_enabled_${group.groupId}")
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onRenameGroup,
                    modifier = Modifier.testTag("rename_group_${group.groupId}")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Edit,
                        contentDescription = "Rename sub-screener group",
                        tint = marketColors.subtleText,
                        modifier = Modifier.size(18.dp)
                    )
                }
                if (canMoveUp) {
                    IconButton(
                        onClick = onMoveUp,
                        modifier = Modifier.testTag("move_up_group_${group.groupId}")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ArrowUpward,
                            contentDescription = "Move group up",
                            tint = marketColors.subtleText,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                if (canMoveDown) {
                    IconButton(
                        onClick = onMoveDown,
                        modifier = Modifier.testTag("move_down_group_${group.groupId}")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ArrowDownward,
                            contentDescription = "Move group down",
                            tint = marketColors.subtleText,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                if (canDeleteGroup) {
                    IconButton(
                        onClick = onDeleteGroup,
                        modifier = Modifier.testTag("delete_group_${group.groupId}")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = "Delete filter group",
                            tint = MaterialTheme.colorScheme.error.copy(alpha = 0.85f),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            // Chartink-Style Group Match Header: Stock passes [ALL / ANY N (- X/Y +)] of the following filters:
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, marketColors.cardBorder.copy(alpha = 0.8f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                FlowRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        contentAlignment = Alignment.CenterStart,
                        modifier = Modifier.height(26.dp)
                    ) {
                        Text(
                            text = "Stock passes",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    CompactTogglePill(
                        label = "ALL",
                        selected = group.matchMode == ConditionMatchMode.ALL,
                        onClick = { onSelectMatchMode(ConditionMatchMode.ALL) },
                        testTag = "group_${group.groupId}_mode_all"
                    )
                    CompactTogglePill(
                        label = "ANY N",
                        selected = isAnyNMode,
                        onClick = { onSelectMatchMode(ConditionMatchMode.AT_LEAST_N) },
                        testTag = "group_${group.groupId}_mode_any_n"
                    )
                    if (isAnyNMode) {
                        Surface(
                            shape = RoundedCornerShape(7.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                            modifier = Modifier.height(26.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                                modifier = Modifier.padding(horizontal = 2.dp)
                            ) {
                                IconButton(
                                    onClick = { onChangeMinPassN((clampedN - 1).coerceAtLeast(1)) },
                                    enabled = clampedN > 1,
                                    modifier = Modifier
                                        .size(24.dp)
                                        .testTag("group_${group.groupId}_n_minus")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Remove,
                                        contentDescription = "Decrease required count",
                                        modifier = Modifier.size(13.dp)
                                    )
                                }
                                Text(
                                    text = "$clampedN/$maxN",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                IconButton(
                                    onClick = { onChangeMinPassN((clampedN + 1).coerceAtMost(maxN)) },
                                    enabled = clampedN < maxN,
                                    modifier = Modifier
                                        .size(24.dp)
                                        .testTag("group_${group.groupId}_n_plus")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Add,
                                        contentDescription = "Increase required count",
                                        modifier = Modifier.size(13.dp)
                                    )
                                }
                            }
                        }
                    }
                    Box(
                        contentAlignment = Alignment.CenterStart,
                        modifier = Modifier.height(26.dp)
                    ) {
                        Text(
                            text = "of the following filters:",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                            color = marketColors.subtleText
                        )
                    }
                }
            }

            // Vertically stacked Child Condition Cards keyed strictly by unique instanceId
            if (group.conditions.isEmpty()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.7f),
                    border = BorderStroke(1.dp, marketColors.cardBorder.copy(alpha = 0.7f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "No filters in this group yet. Tap \"+ Add Condition\" below.",
                        style = MaterialTheme.typography.bodySmall,
                        color = marketColors.subtleText,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp)
                    )
                }
            } else {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    group.conditions.distinctBy { it.instanceId }.forEachIndexed { cIdx, instance ->
                        key("${group.groupId}_${cIdx}_${instance.instanceId}") {
                            ConditionInstanceCard(
                                instance = instance,
                                expanded = expandedByInstanceId[instance.instanceId] == true,
                                onToggleExpanded = {
                                    val next = expandedByInstanceId[instance.instanceId] != true
                                    onSetConditionExpanded(instance.instanceId, next)
                                },
                                onSetExpanded = { next ->
                                    onSetConditionExpanded(instance.instanceId, next)
                                },
                                onToggleEnabled = { checked ->
                                    onUpdateCondition(instance.instanceId) { inst ->
                                        toggleConditionInstanceEnabled(inst, checked)
                                    }
                                },
                                onRemove = { onRemoveCondition(instance.instanceId) },
                                onUpdateSectionConfig = { transformSection ->
                                    onUpdateCondition(instance.instanceId) { inst ->
                                        val updatedSec = transformSection(inst.toSectionConfig())
                                        inst.applySectionConfig(updatedSec)
                                    }
                                }
                            )
                        }
                    }
                }
            }

            // Add Condition inside this group
            Surface(
                shape = RoundedCornerShape(9.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
                onClick = onOpenAddCondition,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(36.dp)
                    .testTag("group_${group.groupId}_add_condition")
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = "Add condition to group",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "Add Condition",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }
}

internal fun toggleConditionInstanceEnabled(
    instance: ScreenerConditionInstance,
    enabled: Boolean
): ScreenerConditionInstance {
    if (!enabled) return instance.copy(enabled = false)
    val sec = instance.toSectionConfig()
    val updatedSec = when (instance.type) {
        ScreenerConditionType.SHAREHOLDING_QOQ -> {
            val base = sec.shareholdingQoqRules.ifEmpty { defaultShareholdingQoqRules() }
            val ensured = if (base.none { it.enabled }) {
                base.map { r -> if (r.metric == ShareholdingQoqMetric.PDF_F_PCT) r.copy(enabled = true) else r }
            } else base
            sec.copy(shareholdingPdfEnabled = true, shareholdingQoqRules = ensured)
        }
        ScreenerConditionType.RETURN_PERIODS -> {
            val base = sec.returnPeriodRules.ifEmpty { defaultReturnPeriodRules() }
            val ensured = if (base.none { it.enabled }) {
                base.map { r -> if (r.period == ReturnPeriod.M1) r.copy(enabled = true) else r }
            } else base
            sec.copy(returnPeriodEnabled = true, returnPeriodRules = ensured)
        }
        ScreenerConditionType.MARGIN_SCORE -> {
            val base = sec.marginScoreRules.ifEmpty { defaultMarginScoreRules() }
            val ensured = if (base.none { it.enabled }) {
                base.map { r -> if (r.metric == MarginFilterMetric.MARGIN_SCORE) r.copy(enabled = true) else r }
            } else base
            sec.copy(marginScoreEnabled = true, marginScoreRules = ensured)
        }
        ScreenerConditionType.UNIFIED_SCORE_GATE -> {
            val base = sec.unifiedScoreGateRules.ifEmpty { defaultUnifiedScoreGateRules() }
            val ensured = if (base.none { it.enabled }) {
                base.map { it.copy(enabled = true) }
            } else base
            sec.copy(unifiedScoreGateEnabled = true, unifiedScoreGateRules = ensured)
        }
        ScreenerConditionType.PRICE_INDICATORS -> {
            val hasSubRules = sec.priceIndicatorRules.isNotEmpty() ||
                sec.priceVsMaRules.isNotEmpty() ||
                sec.downFrom52WHighRules.isNotEmpty() ||
                sec.upFrom52WLowRules.isNotEmpty() ||
                sec.dynamicIndicatorRules.isNotEmpty()
            if (hasSubRules) {
                sec.copy(priceIndicatorsEnabled = true)
            } else {
                sec.copy(
                    priceIndicatorsEnabled = true,
                    priceIndicatorRules = listOf(com.example.domain.model.PriceIndicatorConditionRule(id = "pi_1"))
                )
            }
        }
        ScreenerConditionType.VOLUME -> {
            val hasSubRules = sec.volumeRules.isNotEmpty() || sec.volumeSmaRules.isNotEmpty()
            if (hasSubRules) {
                sec.copy(volumeEnabled = true)
            } else {
                sec.copy(
                    volumeEnabled = true,
                    volumeRules = com.example.domain.model.defaultVolumeConditionRules()
                )
            }
        }
        ScreenerConditionType.DYNAMIC_INDICATORS -> {
            val base = sec.dynamicIndicatorRules.ifEmpty { defaultDynamicIndicatorRules() }
            val ensured = if (base.none { it.enabled }) {
                base.map { it.copy(enabled = true) }
            } else base
            sec.copy(dynamicIndicatorsEnabled = true, dynamicIndicatorRules = ensured)
        }
        else -> return instance.copy(enabled = true)
    }
    return instance.applySectionConfig(updatedSec).copy(enabled = true)
}

internal fun buildConditionInstanceSubtitle(instance: ScreenerConditionInstance): String {
    val sec = instance.toSectionConfig()
    return when (instance.type) {
        ScreenerConditionType.MARKET_CAP -> {
            val first = sec.marketCapRules.firstOrNull { it.enabled } ?: defaultMarketCapRules().first()
            when (first.operator) {
                RuleComparisonOperator.BETWEEN ->
                    "MCap between ${formatCompactNumber(first.minCr)}–${formatCompactNumber(first.maxCr)} Cr"
                RuleComparisonOperator.LESS_THAN ->
                    "MCap < ₹${formatCompactNumber(first.minCr)} Cr"
                RuleComparisonOperator.GREATER_THAN ->
                    "MCap > ₹${formatCompactNumber(first.minCr)} Cr"
            }
        }
        ScreenerConditionType.VOLUME -> {
            val activeRel = sec.volumeRules.filter { it.enabled }
            val activeSma = sec.volumeSmaRules.filter { it.enabled }
            val parts = buildList {
                if (activeRel.isNotEmpty()) {
                    val first = activeRel.first()
                    if (activeRel.size == 1) {
                        val vgMetric = first.vgMetric
                        if (vgMetric != null) {
                            val op = (first.vgOperator ?: com.example.domain.model.VolumeGainerOperator.GT).symbol
                            val threshold = first.vgThreshold ?: vgMetric.defaultThreshold
                            val unit = if (vgMetric.isPercent) "%" else ""
                            add("${vgMetric.shortLabel} $op ${formatCompactNumber(threshold)}$unit")
                        } else {
                            val op = if (first.operator == RuleComparisonOperator.LESS_THAN) "<" else ">"
                            add("${first.timeframe.compactLabel()} Vol $op SMA(${first.smaPeriod}) × ${formatCompactNumber(first.multiplier)}")
                        }
                    } else {
                        add("${activeRel.size} rel vol rule(s)")
                    }
                }
                if (activeSma.isNotEmpty()) {
                    val first = activeSma.first()
                    val op = if (first.operator == RuleComparisonOperator.LESS_THAN) "<" else ">"
                    if (activeSma.size == 1) {
                        add("${first.timeframe.compactLabel()} Vol SMA(${first.smaPeriod}) $op ${formatCompactVolumeThreshold(first.thresholdVolume)}")
                    } else {
                        add("${activeSma.size} Vol SMA rule(s)")
                    }
                }
            }
            if (parts.isEmpty()) "Relative Volume / Vol SMA(n)" else parts.joinToString(" • ")
        }
        ScreenerConditionType.VOLUME_SMA -> {
            val active = sec.volumeSmaRules.filter { it.enabled }
            val first = active.firstOrNull() ?: defaultVolumeSmaConditionRules().first()
            val op = if (first.operator == RuleComparisonOperator.LESS_THAN) "<" else ">"
            if (active.size <= 1) {
                "${first.timeframe.compactLabel()} Vol SMA(${first.smaPeriod}) $op ${formatCompactVolumeThreshold(first.thresholdVolume)}"
            } else {
                "${active.size} rule(s) • Vol SMA(${first.smaPeriod}) $op ${formatCompactVolumeThreshold(first.thresholdVolume)}"
            }
        }
        ScreenerConditionType.TECHNICAL_SCORE -> {
            val active = sec.technicalScoreRules.filter { it.enabled }
            val tfSummary = active.map { it.timeframe.compactLabel() }.distinct().joinToString(", ")
            "${active.size} rule(s)${if (tfSummary.isNotEmpty()) " • $tfSummary" else ""}"
        }
        ScreenerConditionType.FUNDAMENTAL_SCORE -> {
            val activeRules = sec.fundamentalGrowthRules.filter { it.enabled }
            val hasFsScore = activeRules.any { it.metric == com.example.domain.model.FundamentalGrowthMetric.FS_SCORE }
            val hasPeg = activeRules.any { it.metric == com.example.domain.model.FundamentalGrowthMetric.PEG_RATIO }
            val extras = buildList {
                if (hasFsScore) add("FS")
                if (hasPeg) add("PEG")
            }
            val extraLabel = if (extras.isNotEmpty()) " • ${extras.joinToString("/")}" else ""
            "${sec.fundamentalTiers.size} tier(s) & ${activeRules.size} rule(s)$extraLabel"
        }
        ScreenerConditionType.DOWN_52W_HIGH -> {
            val first = sec.downFrom52WHighRules.firstOrNull { it.enabled } ?: defaultDown52WHighRules().first()
            "${first.timeframe.compactLabel()} • ${first.operator.symbol} ${formatCompactNumber(first.thresholdPercent)}%"
        }
        ScreenerConditionType.UP_52W_LOW -> {
            val first = sec.upFrom52WLowRules.firstOrNull { it.enabled } ?: defaultUp52WLowRules().first()
            "${first.timeframe.compactLabel()} • ${first.operator.symbol} ${formatCompactNumber(first.thresholdPercent)}%"
        }
        ScreenerConditionType.PRICE_VS_MA -> {
            val active = sec.priceVsMaRules.filter { it.enabled }
            val tfs = active.map { it.timeframe.compactLabel() }.distinct().joinToString(", ")
            val tfPrefix = if (tfs.isNotEmpty()) tfs else (instance.labelHint ?: "Daily")
            "$tfPrefix • ${active.size} rule(s)"
        }
        ScreenerConditionType.MA_CROSS -> {
            val active = sec.maCrossRules.filter { it.enabled }
            val tfs = active.map { it.timeframe.compactLabel() }.distinct().joinToString(", ")
            val tfPrefix = if (tfs.isNotEmpty()) tfs else "Multi-TF"
            val candleMode = if (sec.maCrossIncludeIncomplete) "Live (LTP)" else "Completed (Close)"
            "$tfPrefix • ${active.size} rule(s) • $candleMode"
        }
        ScreenerConditionType.PRICE_INDICATORS -> {
            val piCount = sec.priceIndicatorRules.count { it.enabled }
            val pmaCount = sec.priceVsMaRules.count { it.enabled }
            val h52Count = sec.downFrom52WHighRules.count { it.enabled }
            val l52Count = sec.upFrom52WLowRules.count { it.enabled }
            val dynCount = sec.dynamicIndicatorRules.count { it.enabled }
            val total = piCount + pmaCount + h52Count + l52Count + dynCount
            val tags = buildList {
                if (piCount > 0) add("$piCount indicator")
                if (pmaCount > 0) add("$pmaCount MA")
                if (h52Count > 0) add("$h52Count 52W High")
                if (l52Count > 0) add("$l52Count 52W Low")
                if (dynCount > 0) add("$dynCount dynamic")
            }
            val candleMode = if (sec.priceIndicatorsIncludeIncomplete) "Live (LTP)" else "Completed (Close)"
            if (total == 0) {
                "0 active rule(s) • $candleMode"
            } else {
                "$total rule(s) (${tags.joinToString(", ")}) • $candleMode"
            }
        }
        ScreenerConditionType.SHAREHOLDING_QOQ -> {
            val active = sec.shareholdingQoqRules.count { it.enabled }
            val modeLabel = when (sec.shareholdingQoqMatchMode) {
                ConditionMatchMode.ALL -> "ALL"
                ConditionMatchMode.ANY -> "ANY"
                ConditionMatchMode.AT_LEAST_N -> "Any ${sec.shareholdingQoqMinMatchCount.coerceIn(1, active.coerceAtLeast(1))}/$active"
            }
            if (active > 0) "$active metric(s) • $modeLabel" else "F% ${sec.shareholdingPdfOperator.symbol} ${formatCompactPdfThreshold(sec.shareholdingPdfThresholdPct)}%"
        }
        ScreenerConditionType.RETURN_PERIODS -> {
            val active = sec.returnPeriodRules.count { it.enabled }
            if (active == 0) "1D% to 5Y% returns" else "$active period(s) active"
        }
        ScreenerConditionType.MARGIN_SCORE -> {
            val active = sec.marginScoreRules.count { it.enabled }
            if (active == 0) "MS, OPM%, NPM%, EBITDA%, Δ%" else "$active metric(s) active"
        }
        ScreenerConditionType.UNIFIED_SCORE_GATE -> buildUnifiedScoreGateSubtitle(sec)
        ScreenerConditionType.DYNAMIC_INDICATORS -> {
            val active = sec.dynamicIndicatorRules.filter { it.enabled }
            if (active.isEmpty()) "0 active rules"
            else active.take(2).joinToString(" • ") { formatDynamicIndicatorRuleSummary(it) } +
                if (active.size > 2) " +${active.size - 2}" else ""
        }
    }
}

@Composable
internal fun ConditionInstanceCard(
    instance: ScreenerConditionInstance,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    onSetExpanded: (Boolean) -> Unit,
    onToggleEnabled: (Boolean) -> Unit,
    onRemove: () -> Unit,
    onUpdateSectionConfig: ((ScreenerConditionConfig) -> ScreenerConditionConfig) -> Unit
) {
    val marketColors = LocalMarketColors.current
    val sectionCfg = remember(instance) { instance.toSectionConfig() }
    val subtitle = remember(instance) { buildConditionInstanceSubtitle(instance) }
    val displayTitle = remember(instance.type, instance.labelHint) {
        val cleanedHint = instance.labelHint
            ?.trim()
            ?.takeIf {
                it.isNotEmpty() &&
                    !it.equals("Daily", ignoreCase = true) &&
                    !it.startsWith("Multi-TF", ignoreCase = true) &&
                    !instance.type.title.contains(it, ignoreCase = true)
            }
        if (cleanedHint != null) {
            "${instance.type.title} ($cleanedHint)"
        } else {
            instance.type.title
        }
    }

    Surface(
        shape = RoundedCornerShape(11.dp),
        color = if (instance.enabled) {
            MaterialTheme.colorScheme.surface
        } else {
            MaterialTheme.colorScheme.surface.copy(alpha = 0.65f)
        },
        border = BorderStroke(
            width = if (instance.enabled) 1.15.dp else 0.9.dp,
            color = if (instance.enabled) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
            } else {
                marketColors.cardBorder
            }
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clipToBounds()
            .testTag("condition_instance_${instance.instanceId}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 9.dp, vertical = 7.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .weight(1f)
                        .clickable { onToggleExpanded() }
                        .padding(vertical = 2.dp)
                        .testTag("condition_instance_expand_${instance.instanceId}")
                ) {
                    Icon(
                        imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = if (expanded) "Collapse $displayTitle" else "Expand $displayTitle",
                        tint = marketColors.subtleText,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        val inlineMetric = remember(instance.type) { instance.type.inlineUnifiedScoreMetric() }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = displayTitle,
                                style = MaterialTheme.typography.titleSmall.copy(fontSize = 13.sp),
                                fontWeight = FontWeight.Bold,
                                color = if (instance.enabled) {
                                    MaterialTheme.colorScheme.onSurface
                                } else {
                                    marketColors.subtleText
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            if (inlineMetric != null) {
                                InlineSectionScoreBadge(
                                    metric = inlineMetric,
                                    cfg = sectionCfg
                                )
                            }
                        }
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                            color = marketColors.subtleText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    IconButton(
                        onClick = onRemove,
                        modifier = Modifier
                            .size(28.dp)
                            .testTag("remove_condition_${instance.instanceId}")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Remove condition",
                            tint = marketColors.subtleText,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                    Switch(
                        checked = instance.enabled,
                        onCheckedChange = { checked ->
                            onToggleEnabled(checked)
                            if (checked) onSetExpanded(true)
                        },
                        modifier = Modifier.testTag("switch_condition_${instance.instanceId}")
                    )
                }
            }

            // Crisp non-animated expansion avoids AnimatedVisibility overlap artifacts inside ModalBottomSheet
            if (expanded) {
                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 7.dp),
                    color = marketColors.cardBorder.copy(alpha = 0.55f)
                )
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val expandedInlineMetric = remember(instance.type) { instance.type.inlineUnifiedScoreMetric() }
                    if (expandedInlineMetric != null) {
                        InlineScoreFilterStrip(
                            metric = expandedInlineMetric,
                            cfg = sectionCfg,
                            onUpdate = onUpdateSectionConfig
                        )
                    }
                    when (instance.type) {
                        ScreenerConditionType.MARKET_CAP -> MarketCapSectionEditor(
                            cfg = sectionCfg,
                            onUpdate = onUpdateSectionConfig
                        )
                        ScreenerConditionType.VOLUME -> VolumeSectionEditor(
                            cfg = sectionCfg,
                            onUpdate = onUpdateSectionConfig
                        )
                        ScreenerConditionType.VOLUME_SMA -> VolumeSmaSectionEditor(
                            cfg = sectionCfg,
                            onUpdate = onUpdateSectionConfig
                        )
                        ScreenerConditionType.TECHNICAL_SCORE -> TechnicalScoreSectionEditor(
                            cfg = sectionCfg,
                            onUpdate = onUpdateSectionConfig
                        )
                        ScreenerConditionType.FUNDAMENTAL_SCORE -> FundamentalScoreSectionEditor(
                            cfg = sectionCfg,
                            onUpdate = onUpdateSectionConfig
                        )
                        ScreenerConditionType.DOWN_52W_HIGH -> Week52SectionEditor(
                            isDownFromHigh = true,
                            cfg = sectionCfg,
                            onUpdate = onUpdateSectionConfig
                        )
                        ScreenerConditionType.UP_52W_LOW -> Week52SectionEditor(
                            isDownFromHigh = false,
                            cfg = sectionCfg,
                            onUpdate = onUpdateSectionConfig
                        )
                        ScreenerConditionType.PRICE_VS_MA -> PriceVsMaSectionEditor(
                            cfg = sectionCfg,
                            onUpdate = onUpdateSectionConfig
                        )
                        ScreenerConditionType.MA_CROSS -> MaCrossSectionEditor(
                            cfg = sectionCfg,
                            onUpdate = onUpdateSectionConfig
                        )
                        ScreenerConditionType.PRICE_INDICATORS -> PriceIndicatorsSectionEditor(
                            cfg = sectionCfg,
                            onUpdate = onUpdateSectionConfig
                        )
                        ScreenerConditionType.SHAREHOLDING_QOQ -> ShareholdingPdfSectionEditor(
                            cfg = sectionCfg,
                            onUpdate = onUpdateSectionConfig
                        )
                        ScreenerConditionType.RETURN_PERIODS -> ReturnPeriodSectionEditor(
                            cfg = sectionCfg,
                            onUpdate = onUpdateSectionConfig
                        )
                        ScreenerConditionType.MARGIN_SCORE -> MarginScoreSectionEditor(
                            cfg = sectionCfg,
                            onUpdate = onUpdateSectionConfig
                        )
                        ScreenerConditionType.UNIFIED_SCORE_GATE -> UnifiedScoreGateSectionEditor(
                            cfg = sectionCfg,
                            onUpdate = onUpdateSectionConfig
                        )
                        ScreenerConditionType.DYNAMIC_INDICATORS -> DynamicIndicatorSectionEditor(
                            cfg = sectionCfg,
                            onUpdate = onUpdateSectionConfig
                        )
                    }
                }
            }
        }
    }
}

private data class ConditionPickerOption(
    val id: String,
    val type: ScreenerConditionType,
    val label: String,
    val hint: String,
    val multiTimeframe: Boolean = false
)

@Composable
private fun AddConditionPickerDialog(
    onDismiss: () -> Unit,
    onSelectCondition: (ScreenerConditionType, Boolean) -> Unit,
    onSelectTemplate: (com.example.domain.model.PriceIndicatorConditionRule) -> Unit = {}
) {
    val marketColors = LocalMarketColors.current
    var query by remember { mutableStateOf("") }
    val options = remember {
        listOf(
            ConditionPickerOption("mcap", ScreenerConditionType.MARKET_CAP, "1. Market Cap", "Market Cap > / < / between ₹ Cr"),
            ConditionPickerOption("vol", ScreenerConditionType.VOLUME, "2. Volume & Relative Volume", "Volume vs SMA(n) × multiplier, or Volume SMA(n) > threshold"),
            ConditionPickerOption("ts", ScreenerConditionType.TECHNICAL_SCORE, "3. Technical Score (TS)", "Rating or numeric TS threshold"),
            ConditionPickerOption("fs", ScreenerConditionType.FUNDAMENTAL_SCORE, "4. Fundamental Score (FS)", "Quality tier & QoQ / YoY / TTM growth"),
            ConditionPickerOption("sh", ScreenerConditionType.SHAREHOLDING_QOQ, "5. Shareholding QoQ (SS / F%)", "Promoter / FII / DII / F% quarterly change"),
            ConditionPickerOption("ms", ScreenerConditionType.MARGIN_SCORE, "6. Margin Score (MS)", "MS, OPM%, NPM%, EBITDA%, Margin Δ%"),
            ConditionPickerOption("ret", ScreenerConditionType.RETURN_PERIODS, "7. Multi-Period Returns (RS)", "1D% to 5Y% return thresholds"),
            ConditionPickerOption("usg", ScreenerConditionType.UNIFIED_SCORE_GATE, "8. Unified Scores Gate (Any N of 7)", "Match Any N of TOT, TS, FS, RS, SS, MS, MAS & attribute tags"),
            ConditionPickerOption("pi", ScreenerConditionType.PRICE_INDICATORS, "9. Price Indicators (Multi-TF)", "5m–1D • Live/Completed • SMA/EMA, VWAP, Supertrend, BB, Ichimoku, 52W, RSI"),
            ConditionPickerOption("mac", ScreenerConditionType.MA_CROSS, "10. EMA / SMA Crossover (Multi-TF)", "5m–1D • Live/Completed • Fast EMA/SMA(N) vs Slow EMA/SMA(N)")
        )
    }
    val metrics = remember {
        ScreenerMetricCatalog.canonicalMetrics
    }
    val filteredOptions = remember(options, query) {
        val q = query.trim().lowercase(Locale.US)
        if (q.isEmpty()) options
        else options.filter {
            it.label.lowercase(Locale.US).contains(q) || it.hint.lowercase(Locale.US).contains(q)
        }
    }
    val filteredMetrics = remember(metrics, query) {
        val q = query.trim().lowercase(Locale.US)
        if (q.isEmpty()) metrics
        else metrics.filter {
            it.label.lowercase(Locale.US).contains(q) ||
                it.shortLabel.lowercase(Locale.US).contains(q) ||
                it.category.lowercase(Locale.US).contains(q) ||
                it.hint.lowercase(Locale.US).contains(q) ||
                it.key.lowercase(Locale.US).contains(q)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "Add Filter Condition",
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
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    placeholder = { Text("Search metrics (MAS, TS, FS, RSI, F%, VG…)", style = MaterialTheme.typography.labelSmall) },
                    shape = RoundedCornerShape(9.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("pick_condition_search")
                )
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(360.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    itemsIndexed(
                        items = filteredOptions,
                        key = { _, opt -> opt.id },
                        contentType = { _, _ -> "condition_option" }
                    ) { _, opt ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                            border = BorderStroke(1.dp, marketColors.cardBorder),
                            onClick = { onSelectCondition(opt.type, opt.multiTimeframe) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("pick_condition_${opt.id}")
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = opt.label,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = opt.hint,
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                                    color = marketColors.subtleText
                                )
                            }
                        }
                    }

                    if (filteredMetrics.isNotEmpty()) {
                        item(key = "canonical_metrics_header", contentType = "metrics_header") {
                            Text(
                                text = "Metrics (${filteredMetrics.size})",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(top = 6.dp, bottom = 2.dp, start = 2.dp)
                            )
                        }
                        itemsIndexed(
                            items = filteredMetrics,
                            key = { _, metric -> "metric_${metric.key}" },
                            contentType = { _, _ -> "condition_metric" }
                        ) { _, metric ->
                            Surface(
                                shape = RoundedCornerShape(9.dp),
                                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.35f),
                                border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)),
                                onClick = {
                                    onSelectTemplate(metric.buildThresholdRule(id = nextRuleId("pi")))
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("pick_metric_${metric.key}")
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(1.dp)
                                    ) {
                                        Text(
                                            text = metric.label,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (metric.hint.isNotBlank()) {
                                            Text(
                                                text = metric.hint,
                                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                                color = marketColors.subtleText,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                    Text(
                                        text = metric.category,
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                                        color = marketColors.subtleText,
                                        modifier = Modifier.padding(start = 8.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MatchConditionsBar(
    title: String,
    mode: ConditionMatchMode,
    minCount: Int,
    maxCount: Int,
    onSelectMode: (ConditionMatchMode) -> Unit,
    onChangeMinCount: (Int) -> Unit,
    testTagPrefix: String
) {
    val marketColors = LocalMarketColors.current
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        border = BorderStroke(1.dp, marketColors.cardBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = when (mode) {
                        ConditionMatchMode.ALL -> "ALL (AND)"
                        ConditionMatchMode.ANY -> "ANY (OR)"
                        ConditionMatchMode.AT_LEAST_N -> "$minCount / $maxCount"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                CompactTogglePill(
                    label = "Match ALL (AND)",
                    selected = mode == ConditionMatchMode.ALL,
                    onClick = { onSelectMode(ConditionMatchMode.ALL) },
                    testTag = "${testTagPrefix}_mode_all"
                )
                CompactTogglePill(
                    label = "Match ANY (OR)",
                    selected = mode == ConditionMatchMode.ANY,
                    onClick = { onSelectMode(ConditionMatchMode.ANY) },
                    testTag = "${testTagPrefix}_mode_any"
                )
                CompactTogglePill(
                    label = "At least N",
                    selected = mode == ConditionMatchMode.AT_LEAST_N,
                    onClick = { onSelectMode(ConditionMatchMode.AT_LEAST_N) },
                    testTag = "${testTagPrefix}_mode_at_least_n"
                )
                if (mode == ConditionMatchMode.AT_LEAST_N) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        IconButton(
                            onClick = { onChangeMinCount((minCount - 1).coerceAtLeast(1)) },
                            enabled = minCount > 1,
                            modifier = Modifier
                                .size(26.dp)
                                .testTag("${testTagPrefix}_n_minus")
                        ) {
                            Icon(Icons.Rounded.Remove, contentDescription = "Decrease N", modifier = Modifier.size(14.dp))
                        }
                        Text(
                            text = "$minCount/$maxCount",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold
                        )
                        IconButton(
                            onClick = { onChangeMinCount((minCount + 1).coerceAtMost(maxCount)) },
                            enabled = minCount < maxCount,
                            modifier = Modifier
                                .size(26.dp)
                                .testTag("${testTagPrefix}_n_plus")
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = "Increase N", modifier = Modifier.size(14.dp))
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ShareholdingPdfSectionEditor(
    cfg: ScreenerConditionConfig,
    onUpdate: ((ScreenerConditionConfig) -> ScreenerConditionConfig) -> Unit
) {
    val marketColors = LocalMarketColors.current
    val baseRules = remember(cfg.shareholdingQoqRules, cfg.shareholdingPdfOperator, cfg.shareholdingPdfThresholdPct) {
        val byMetric = cfg.shareholdingQoqRules.associateBy { it.metric }
        ShareholdingQoqMetric.entries.map { metric ->
            byMetric[metric] ?: ShareholdingQoqConditionRule(
                id = "sh_${metric.name.lowercase()}",
                metric = metric,
                operator = if (metric == ShareholdingQoqMetric.PDF_F_PCT) {
                    cfg.shareholdingPdfOperator
                } else {
                    PdfComparisonOperator.GREATER_THAN
                },
                thresholdPct = if (metric == ShareholdingQoqMetric.PDF_F_PCT) {
                    cfg.shareholdingPdfThresholdPct
                } else {
                    0.0
                },
                enabled = false
            )
        }
    }
    val enabledCount = baseRules.count { it.enabled }.coerceAtLeast(1)

    fun applyPresetF(op: PdfComparisonOperator, threshold: Double) {
        onUpdate { current ->
            val byMetric = current.shareholdingQoqRules
                .ifEmpty { defaultShareholdingQoqRules() }
                .associateBy { it.metric }
            val merged = ShareholdingQoqMetric.entries.map { m ->
                val existing = byMetric[m] ?: ShareholdingQoqConditionRule(
                    id = "sh_${m.name.lowercase()}",
                    metric = m,
                    operator = PdfComparisonOperator.GREATER_THAN,
                    thresholdPct = 0.0,
                    enabled = false
                )
                if (m == ShareholdingQoqMetric.PDF_F_PCT) {
                    existing.copy(operator = op, thresholdPct = threshold, enabled = true)
                } else {
                    existing
                }
            }
            val newMax = merged.count { it.enabled }.coerceAtLeast(1)
            current.copy(
                shareholdingPdfEnabled = true,
                shareholdingPdfOperator = op,
                shareholdingPdfThresholdPct = threshold,
                shareholdingQoqRules = merged,
                shareholdingQoqMinMatchCount = current.shareholdingQoqMinMatchCount.coerceIn(1, newMax)
            )
        }
    }

    val fRule = baseRules.firstOrNull { it.metric == ShareholdingQoqMetric.PDF_F_PCT }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = "QoQ Shareholding changes: FII%, DII%, Promoter (PR%), and combined PDF (F% = P+F+D QoQ).",
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
            color = marketColors.subtleText
        )

        MatchConditionsBar(
            title = "Pass Shareholding Rules (${baseRules.count { it.enabled }} selected)",
            mode = cfg.shareholdingQoqMatchMode,
            minCount = cfg.shareholdingQoqMinMatchCount.coerceIn(1, enabledCount),
            maxCount = enabledCount,
            onSelectMode = { mode ->
                onUpdate { current ->
                    val currentRules = current.shareholdingQoqRules.ifEmpty { defaultShareholdingQoqRules() }
                    val maxN = currentRules.count { it.enabled }.coerceAtLeast(1)
                    val nextN = if (mode == ConditionMatchMode.AT_LEAST_N) {
                        current.shareholdingQoqMinMatchCount.coerceIn(if (maxN >= 2) 2 else 1, maxN)
                    } else {
                        current.shareholdingQoqMinMatchCount.coerceIn(1, maxN)
                    }
                    current.copy(
                        shareholdingPdfEnabled = true,
                        shareholdingQoqRules = currentRules,
                        shareholdingQoqMatchMode = mode,
                        shareholdingQoqMinMatchCount = nextN
                    )
                }
            },
            onChangeMinCount = { count ->
                onUpdate { current ->
                    val currentRules = current.shareholdingQoqRules.ifEmpty { defaultShareholdingQoqRules() }
                    val maxN = currentRules.count { it.enabled }.coerceAtLeast(1)
                    current.copy(
                        shareholdingPdfEnabled = true,
                        shareholdingQoqRules = currentRules,
                        shareholdingQoqMatchMode = ConditionMatchMode.AT_LEAST_N,
                        shareholdingQoqMinMatchCount = count.coerceIn(1, maxN)
                    )
                }
            },
            testTagPrefix = "sh_qoq_match"
        )

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            CompactTogglePill(
                label = "F% ≥ 0%",
                selected = fRule?.enabled == true &&
                    fRule.operator == PdfComparisonOperator.GREATER_THAN_OR_EQUAL &&
                    abs(fRule.thresholdPct) < 1e-6,
                onClick = { applyPresetF(PdfComparisonOperator.GREATER_THAN_OR_EQUAL, 0.0) },
                testTag = "pdf_preset_gte_zero"
            )
            CompactTogglePill(
                label = "F% > 0%",
                selected = fRule?.enabled == true &&
                    fRule.operator == PdfComparisonOperator.GREATER_THAN &&
                    abs(fRule.thresholdPct) < 1e-6,
                onClick = { applyPresetF(PdfComparisonOperator.GREATER_THAN, 0.0) },
                testTag = "pdf_preset_gt_zero"
            )
            CompactTogglePill(
                label = "F% ≥ +1%",
                selected = fRule?.enabled == true &&
                    fRule.operator == PdfComparisonOperator.GREATER_THAN_OR_EQUAL &&
                    abs(fRule.thresholdPct - 1.0) < 1e-6,
                onClick = { applyPresetF(PdfComparisonOperator.GREATER_THAN_OR_EQUAL, 1.0) },
                testTag = "pdf_preset_gte_1"
            )
            CompactTogglePill(
                label = "F% ≥ +2%",
                selected = fRule?.enabled == true &&
                    fRule.operator == PdfComparisonOperator.GREATER_THAN_OR_EQUAL &&
                    abs(fRule.thresholdPct - 2.0) < 1e-6,
                onClick = { applyPresetF(PdfComparisonOperator.GREATER_THAN_OR_EQUAL, 2.0) },
                testTag = "pdf_preset_gte_2"
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            baseRules.forEach { rule ->
                ShareholdingQoqRuleRow(
                    rule = rule,
                    onUpdateRule = { updated ->
                        onUpdate { current ->
                            val byMetric = current.shareholdingQoqRules
                                .ifEmpty { defaultShareholdingQoqRules() }
                                .associateBy { it.metric }
                            val merged = ShareholdingQoqMetric.entries.map { m ->
                                if (m == updated.metric) updated
                                else byMetric[m] ?: ShareholdingQoqConditionRule(
                                    id = "sh_${m.name.lowercase()}",
                                    metric = m,
                                    operator = PdfComparisonOperator.GREATER_THAN,
                                    thresholdPct = 0.0,
                                    enabled = false
                                )
                            }
                            val newMax = merged.count { it.enabled }.coerceAtLeast(1)
                            val updatedF = merged.firstOrNull { it.metric == ShareholdingQoqMetric.PDF_F_PCT }
                            current.copy(
                                shareholdingPdfEnabled = current.shareholdingPdfEnabled || updated.enabled,
                                shareholdingPdfOperator = updatedF?.operator ?: current.shareholdingPdfOperator,
                                shareholdingPdfThresholdPct = updatedF?.thresholdPct ?: current.shareholdingPdfThresholdPct,
                                shareholdingQoqRules = merged,
                                shareholdingQoqMinMatchCount = current.shareholdingQoqMinMatchCount.coerceIn(1, newMax)
                            )
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun ShareholdingQoqRuleRow(
    rule: ShareholdingQoqConditionRule,
    onUpdateRule: (ShareholdingQoqConditionRule) -> Unit
) {
    val marketColors = LocalMarketColors.current
    var textValue by remember(rule.id) {
        mutableStateOf(formatCompactPdfThreshold(rule.thresholdPct))
    }
    LaunchedEffect(rule.thresholdPct) {
        val currentParsed = textValue.toDoubleOrNull()
        if (currentParsed == null || abs(currentParsed - rule.thresholdPct) > 1e-6) {
            textValue = formatCompactPdfThreshold(rule.thresholdPct)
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
            .testTag("sh_qoq_rule_row_${rule.metric.name.lowercase()}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            CompactTogglePill(
                label = rule.metric.label,
                selected = rule.enabled,
                onClick = { onUpdateRule(rule.copy(enabled = !rule.enabled)) },
                testTag = "sh_qoq_toggle_${rule.metric.name.lowercase()}"
            )

            CompactDropdownPill(
                selectedLabel = rule.operator.label,
                options = PdfComparisonOperator.entries.map { it to it.label },
                onSelect = { op -> onUpdateRule(rule.copy(operator = op, enabled = true)) },
                accent = true,
                testTag = "sh_qoq_op_${rule.metric.name.lowercase()}"
            )

            OutlinedTextField(
                value = textValue,
                onValueChange = { raw ->
                    val cleaned = raw.filter { it.isDigit() || it == '.' || it == '-' || it == '+' }
                    textValue = cleaned
                    cleaned.toDoubleOrNull()?.let { parsed ->
                        val clamped = parsed.coerceIn(-100.0, 100.0)
                        onUpdateRule(rule.copy(thresholdPct = clamped, enabled = true))
                    }
                },
                singleLine = true,
                suffix = { Text("%", style = MaterialTheme.typography.labelSmall) },
                placeholder = { Text("0", style = MaterialTheme.typography.labelSmall) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                textStyle = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier
                    .weight(1f)
                    .testTag("sh_qoq_input_${rule.metric.name.lowercase()}")
            )
        }
    }
}

private fun formatCompactPdfThreshold(value: Double): String {
    return if (abs(value - value.toLong().toDouble()) < 1e-6) {
        value.toLong().toString()
    } else {
        String.format(Locale.US, "%.2f", value).trimEnd('0').trimEnd('.')
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReturnPeriodSectionEditor(
    cfg: ScreenerConditionConfig,
    onUpdate: ((ScreenerConditionConfig) -> ScreenerConditionConfig) -> Unit
) {
    val marketColors = LocalMarketColors.current
    val baseRules = remember(cfg.returnPeriodRules) {
        val byPeriod = cfg.returnPeriodRules.associateBy { it.period }
        ReturnPeriod.entries.map { period ->
            byPeriod[period] ?: ReturnPeriodConditionRule(
                id = "ret_${period.name.lowercase()}",
                period = period,
                operator = RuleComparisonOperator.GREATER_THAN,
                thresholdPercent = 0.0,
                enabled = false
            )
        }
    }
    val enabledCount = baseRules.count { it.enabled }.coerceAtLeast(1)

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = "Filter by multi-period returns (1D%–5Y%). Enter any positive or negative % threshold (n).",
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
            color = marketColors.subtleText
        )

        MatchConditionsBar(
            title = "Pass Return Rules (${baseRules.count { it.enabled }} selected)",
            mode = cfg.returnPeriodMatchMode,
            minCount = cfg.returnPeriodMinMatchCount.coerceIn(1, enabledCount),
            maxCount = enabledCount,
            onSelectMode = { mode ->
                onUpdate { current ->
                    val currentRules = current.returnPeriodRules.ifEmpty { defaultReturnPeriodRules() }
                    val maxN = currentRules.count { it.enabled }.coerceAtLeast(1)
                    val nextN = if (mode == ConditionMatchMode.AT_LEAST_N) {
                        current.returnPeriodMinMatchCount.coerceIn(if (maxN >= 2) 2 else 1, maxN)
                    } else {
                        current.returnPeriodMinMatchCount.coerceIn(1, maxN)
                    }
                    current.copy(
                        returnPeriodEnabled = true,
                        returnPeriodMatchMode = mode,
                        returnPeriodMinMatchCount = nextN
                    )
                }
            },
            onChangeMinCount = { count ->
                onUpdate { current ->
                    val currentRules = current.returnPeriodRules.ifEmpty { defaultReturnPeriodRules() }
                    val maxN = currentRules.count { it.enabled }.coerceAtLeast(1)
                    current.copy(
                        returnPeriodEnabled = true,
                        returnPeriodMatchMode = ConditionMatchMode.AT_LEAST_N,
                        returnPeriodMinMatchCount = count.coerceIn(1, maxN)
                    )
                }
            },
            testTagPrefix = "return_match"
        )

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            baseRules.forEach { rule ->
                ReturnPeriodRuleRow(
                    rule = rule,
                    onUpdateRule = { updated ->
                        onUpdate { current ->
                            val byPeriod = current.returnPeriodRules
                                .ifEmpty { defaultReturnPeriodRules() }
                                .associateBy { it.period }
                            val merged = ReturnPeriod.entries.map { p ->
                                if (p == updated.period) updated
                                else byPeriod[p] ?: ReturnPeriodConditionRule(
                                    id = "ret_${p.name.lowercase()}",
                                    period = p,
                                    operator = RuleComparisonOperator.GREATER_THAN,
                                    thresholdPercent = 0.0,
                                    enabled = false
                                )
                            }
                            val newMax = merged.count { it.enabled }.coerceAtLeast(1)
                            current.copy(
                                returnPeriodEnabled = current.returnPeriodEnabled || updated.enabled,
                                returnPeriodRules = merged,
                                returnPeriodMinMatchCount = current.returnPeriodMinMatchCount.coerceIn(1, newMax)
                            )
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun ReturnPeriodRuleRow(
    rule: ReturnPeriodConditionRule,
    onUpdateRule: (ReturnPeriodConditionRule) -> Unit
) {
    val marketColors = LocalMarketColors.current
    var textValue by remember(rule.id) {
        mutableStateOf(formatCompactPdfThreshold(rule.thresholdPercent))
    }
    LaunchedEffect(rule.thresholdPercent) {
        val currentParsed = textValue.toDoubleOrNull()
        if (currentParsed == null || abs(currentParsed - rule.thresholdPercent) > 1e-6) {
            textValue = formatCompactPdfThreshold(rule.thresholdPercent)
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
            .testTag("return_rule_row_${rule.period.name.lowercase()}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            CompactTogglePill(
                label = rule.period.label,
                selected = rule.enabled,
                onClick = { onUpdateRule(rule.copy(enabled = !rule.enabled)) },
                testTag = "return_rule_toggle_${rule.period.name.lowercase()}"
            )

            val isGreater = rule.operator != RuleComparisonOperator.LESS_THAN
            Surface(
                shape = RoundedCornerShape(7.dp),
                color = MaterialTheme.colorScheme.secondaryContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                onClick = {
                    val nextOp = if (isGreater) RuleComparisonOperator.LESS_THAN else RuleComparisonOperator.GREATER_THAN
                    onUpdateRule(rule.copy(operator = nextOp, enabled = true))
                },
                modifier = Modifier
                    .height(30.dp)
                    .width(42.dp)
                    .testTag("return_rule_op_${rule.period.name.lowercase()}")
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = if (isGreater) ">" else "<",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            OutlinedTextField(
                value = textValue,
                onValueChange = { raw ->
                    val cleaned = raw.filter { it.isDigit() || it == '.' || it == '-' || it == '+' }
                    textValue = cleaned
                    cleaned.toDoubleOrNull()?.let { parsed ->
                        val clamped = parsed.coerceIn(-1000.0, 100000.0)
                        onUpdateRule(rule.copy(thresholdPercent = clamped, enabled = true))
                    }
                },
                singleLine = true,
                suffix = { Text("%", style = MaterialTheme.typography.labelSmall) },
                placeholder = { Text("0", style = MaterialTheme.typography.labelSmall) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                textStyle = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier
                    .weight(1f)
                    .testTag("return_rule_input_${rule.period.name.lowercase()}")
            )
        }
    }
}

@Composable
private fun MarginScoreSectionEditor(
    cfg: ScreenerConditionConfig,
    onUpdate: ((ScreenerConditionConfig) -> ScreenerConditionConfig) -> Unit
) {
    val marketColors = LocalMarketColors.current
    val baseRules = remember(cfg.marginScoreRules) {
        val byMetric = cfg.marginScoreRules.associateBy { it.metric }
        val defaults = defaultMarginScoreRules().associateBy { it.metric }
        MarginFilterMetric.entries.map { metric ->
            byMetric[metric] ?: defaults[metric] ?: MarginScoreConditionRule(
                id = "ms_${metric.name.lowercase()}",
                metric = metric,
                operator = RuleComparisonOperator.GREATER_THAN,
                threshold = 0.0,
                enabled = false
            )
        }
    }
    val enabledCount = baseRules.count { it.enabled }.coerceAtLeast(1)

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = "Filter by Margin Score (MS 0–100), OPM%, NPM%, EBITDA%, and Margin Δ% improvement.",
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
            color = marketColors.subtleText
        )

        MatchConditionsBar(
            title = "Pass Margin Rules (${baseRules.count { it.enabled }} selected)",
            mode = cfg.marginScoreMatchMode,
            minCount = cfg.marginScoreMinMatchCount.coerceIn(1, enabledCount),
            maxCount = enabledCount,
            onSelectMode = { mode ->
                onUpdate { current ->
                    val currentRules = current.marginScoreRules.ifEmpty { defaultMarginScoreRules() }
                    val maxN = currentRules.count { it.enabled }.coerceAtLeast(1)
                    val nextN = if (mode == ConditionMatchMode.AT_LEAST_N) {
                        current.marginScoreMinMatchCount.coerceIn(if (maxN >= 2) 2 else 1, maxN)
                    } else {
                        current.marginScoreMinMatchCount.coerceIn(1, maxN)
                    }
                    current.copy(
                        marginScoreEnabled = true,
                        marginScoreRules = currentRules,
                        marginScoreMatchMode = mode,
                        marginScoreMinMatchCount = nextN
                    )
                }
            },
            onChangeMinCount = { count ->
                onUpdate { current ->
                    val currentRules = current.marginScoreRules.ifEmpty { defaultMarginScoreRules() }
                    val maxN = currentRules.count { it.enabled }.coerceAtLeast(1)
                    current.copy(
                        marginScoreEnabled = true,
                        marginScoreRules = currentRules,
                        marginScoreMatchMode = ConditionMatchMode.AT_LEAST_N,
                        marginScoreMinMatchCount = count.coerceIn(1, maxN)
                    )
                }
            },
            testTagPrefix = "margin_match"
        )

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            baseRules.forEach { rule ->
                MarginScoreRuleRow(
                    rule = rule,
                    onUpdateRule = { updated ->
                        onUpdate { current ->
                            val byMetric = current.marginScoreRules
                                .ifEmpty { defaultMarginScoreRules() }
                                .associateBy { it.metric }
                            val defaults = defaultMarginScoreRules().associateBy { it.metric }
                            val merged = MarginFilterMetric.entries.map { m ->
                                if (m == updated.metric) updated
                                else byMetric[m] ?: defaults[m] ?: MarginScoreConditionRule(
                                    id = "ms_${m.name.lowercase()}",
                                    metric = m,
                                    operator = RuleComparisonOperator.GREATER_THAN,
                                    threshold = 0.0,
                                    enabled = false
                                )
                            }
                            val newMax = merged.count { it.enabled }.coerceAtLeast(1)
                            current.copy(
                                marginScoreEnabled = current.marginScoreEnabled || updated.enabled,
                                marginScoreRules = merged,
                                marginScoreMinMatchCount = current.marginScoreMinMatchCount.coerceIn(1, newMax)
                            )
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun MarginScoreRuleRow(
    rule: MarginScoreConditionRule,
    onUpdateRule: (MarginScoreConditionRule) -> Unit
) {
    val marketColors = LocalMarketColors.current
    var textValue by remember(rule.id) {
        mutableStateOf(formatCompactPdfThreshold(rule.threshold))
    }
    LaunchedEffect(rule.threshold) {
        val currentParsed = textValue.toDoubleOrNull()
        if (currentParsed == null || abs(currentParsed - rule.threshold) > 1e-6) {
            textValue = formatCompactPdfThreshold(rule.threshold)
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
            .testTag("margin_rule_row_${rule.metric.name.lowercase()}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            CompactTogglePill(
                label = rule.metric.shortLabel,
                selected = rule.enabled,
                onClick = { onUpdateRule(rule.copy(enabled = !rule.enabled)) },
                testTag = "margin_rule_toggle_${rule.metric.name.lowercase()}"
            )

            val isGreater = rule.operator != RuleComparisonOperator.LESS_THAN
            Surface(
                shape = RoundedCornerShape(7.dp),
                color = MaterialTheme.colorScheme.secondaryContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                onClick = {
                    val nextOp = if (isGreater) RuleComparisonOperator.LESS_THAN else RuleComparisonOperator.GREATER_THAN
                    onUpdateRule(rule.copy(operator = nextOp, enabled = true))
                },
                modifier = Modifier
                    .height(30.dp)
                    .width(42.dp)
                    .testTag("margin_rule_op_${rule.metric.name.lowercase()}")
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = if (isGreater) ">" else "<",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            OutlinedTextField(
                value = textValue,
                onValueChange = { raw ->
                    val cleaned = raw.filter { it.isDigit() || it == '.' || it == '-' || it == '+' }
                    textValue = cleaned
                    cleaned.toDoubleOrNull()?.let { parsed ->
                        val clamped = if (rule.metric == MarginFilterMetric.MARGIN_SCORE) {
                            parsed.coerceIn(0.0, 100.0)
                        } else {
                            parsed.coerceIn(-200.0, 200.0)
                        }
                        onUpdateRule(rule.copy(threshold = clamped, enabled = true))
                    }
                },
                singleLine = true,
                suffix = if (rule.metric.unitSuffix.isNotEmpty()) {
                    { Text(rule.metric.unitSuffix, style = MaterialTheme.typography.labelSmall) }
                } else null,
                placeholder = { Text("0", style = MaterialTheme.typography.labelSmall) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                textStyle = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier
                    .weight(1f)
                    .testTag("margin_rule_input_${rule.metric.name.lowercase()}")
            )
        }
    }
}
