package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Save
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
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.model.ConditionLogic
import com.example.domain.model.ConditionMatchMode
import com.example.domain.model.MarginFilterMetric
import com.example.domain.model.MarginScoreConditionRule
import com.example.domain.model.PdfComparisonOperator
import com.example.domain.model.ReturnPeriod
import com.example.domain.model.ReturnPeriodConditionRule
import com.example.domain.model.RuleComparisonOperator
import com.example.domain.model.ScreenerConditionConfig
import com.example.domain.model.ShareholdingQoqConditionRule
import com.example.domain.model.ShareholdingQoqMetric
import java.util.Locale
import kotlin.math.abs
import com.example.domain.model.defaultDown52WHighRules
import com.example.domain.model.defaultMarginScoreRules
import com.example.domain.model.defaultMarketCapRules
import com.example.domain.model.defaultReturnPeriodRules
import com.example.domain.model.defaultShareholdingQoqRules
import com.example.domain.model.defaultUp52WLowRules
import com.example.ui.theme.LocalMarketColors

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
    onToggleAlert: ((Boolean) -> Unit)? = null
) {
    var editedName by remember(activeScreenerName, isCustomScreener) {
        mutableStateOf(activeScreenerName)
    }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val focusManager = LocalFocusManager.current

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
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 12.dp)
                .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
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
                if (onDeleteCustom != null) {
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
                    Text("Reset")
                }
            }

            OutlinedTextField(
                value = editedName,
                onValueChange = { editedName = it },
                label = { Text("Screener Name") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("edit_screener_name_input")
            )

            if (isCustomScreener && onToggleAlert != null) {
                    val marketColors = LocalMarketColors.current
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
                                        text = if (isAlertEnabled) "Alert Active" else "Set Alert",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = "Toast alert when stocks match during live market hours",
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

            // Global Match ALL (AND) / Match ANY (OR) / At least N Bar
            val enabledSectionCount = conditionConfig.enabledSectionCount().coerceAtLeast(1)
            MatchConditionsBar(
                title = "Match Conditions (${conditionConfig.enabledSectionCount()} active)",
                mode = conditionConfig.overallMatchMode,
                minCount = conditionConfig.overallMinMatchCount.coerceIn(1, enabledSectionCount),
                maxCount = enabledSectionCount,
                onSelectMode = { mode ->
                    onUpdateConditionConfig { cfg ->
                        val total = cfg.enabledSectionCount().coerceAtLeast(1)
                        val defaultN = if (mode == ConditionMatchMode.AT_LEAST_N) {
                            cfg.overallMinMatchCount.coerceIn(if (total >= 2) 2 else 1, total)
                        } else {
                            cfg.overallMinMatchCount.coerceIn(1, total)
                        }
                        cfg.copy(overallMatchMode = mode, overallMinMatchCount = defaultN)
                    }
                },
                onChangeMinCount = { count ->
                    onUpdateConditionConfig { cfg ->
                        val maxN = cfg.enabledSectionCount().coerceAtLeast(1)
                        cfg.copy(
                            overallMatchMode = ConditionMatchMode.AT_LEAST_N,
                            overallMinMatchCount = count.coerceIn(1, maxN)
                        )
                    }
                },
                testTagPrefix = "match"
            )

            // 1. Market Cap
            val mcapFirst = conditionConfig.marketCapRules.firstOrNull { it.enabled }
                ?: defaultMarketCapRules().first()
            val mcapSubtitle = when (mcapFirst.operator) {
                RuleComparisonOperator.BETWEEN ->
                    "MCap between ${formatCompactNumber(mcapFirst.minCr)}–${formatCompactNumber(mcapFirst.maxCr)} Cr"
                RuleComparisonOperator.LESS_THAN ->
                    "MCap < ₹${formatCompactNumber(mcapFirst.minCr)} Cr"
                RuleComparisonOperator.GREATER_THAN ->
                    "MCap > ₹${formatCompactNumber(mcapFirst.minCr)} Cr"
            }
            ConditionSectionCard(
                title = "1. Market Cap",
                subtitle = mcapSubtitle,
                enabled = conditionConfig.marketCapEnabled,
                onToggleEnabled = { enabled ->
                    onUpdateConditionConfig { it.copy(marketCapEnabled = enabled) }
                },
                joinOperator = null,
                onToggleJoin = null,
                initialExpanded = false,
                testTag = "condition_card_market_cap"
            ) {
                MarketCapSectionEditor(
                    cfg = conditionConfig,
                    onUpdate = onUpdateConditionConfig
                )
            }

            // 2. Volume
            val activeVolCount = conditionConfig.volumeRules.count { it.enabled }
            ConditionSectionCard(
                title = "2. Volume",
                subtitle = "$activeVolCount rule(s) • [TF] Vol >/< (SMA x) * y",
                enabled = conditionConfig.volumeEnabled,
                onToggleEnabled = { enabled ->
                    onUpdateConditionConfig { it.copy(volumeEnabled = enabled) }
                },
                joinOperator = conditionConfig.volumeJoin,
                onToggleJoin = {
                    onUpdateConditionConfig { it.copy(volumeJoin = it.volumeJoin.toggle()) }
                },
                initialExpanded = false,
                testTag = "condition_card_volume"
            ) {
                VolumeSectionEditor(
                    cfg = conditionConfig,
                    onUpdate = onUpdateConditionConfig
                )
            }

            // 3. Technical Score
            val activeTsCount = conditionConfig.technicalScoreRules.count { it.enabled }
            ConditionSectionCard(
                title = "3. Technical Score",
                subtitle = "$activeTsCount rule(s) • Rating or Score threshold",
                enabled = conditionConfig.technicalScoreEnabled,
                onToggleEnabled = { enabled ->
                    onUpdateConditionConfig { it.copy(technicalScoreEnabled = enabled) }
                },
                joinOperator = conditionConfig.technicalScoreJoin,
                onToggleJoin = {
                    onUpdateConditionConfig { it.copy(technicalScoreJoin = it.technicalScoreJoin.toggle()) }
                },
                initialExpanded = false,
                testTag = "condition_card_technical_score"
            ) {
                TechnicalScoreSectionEditor(
                    cfg = conditionConfig,
                    onUpdate = onUpdateConditionConfig
                )
            }

            // 4. Fundamental Score
            val activeFgCount = conditionConfig.fundamentalGrowthRules.count { it.enabled }
            ConditionSectionCard(
                title = "4. Fundamental Score",
                subtitle = "Quality Tier & $activeFgCount growth rule(s)",
                enabled = conditionConfig.fundamentalScoreEnabled,
                onToggleEnabled = { enabled ->
                    onUpdateConditionConfig { it.copy(fundamentalScoreEnabled = enabled) }
                },
                joinOperator = conditionConfig.fundamentalScoreJoin,
                onToggleJoin = {
                    onUpdateConditionConfig { it.copy(fundamentalScoreJoin = it.fundamentalScoreJoin.toggle()) }
                },
                initialExpanded = false,
                testTag = "condition_card_fundamental_score"
            ) {
                FundamentalScoreSectionEditor(
                    cfg = conditionConfig,
                    onUpdate = onUpdateConditionConfig
                )
            }

            // 5. Down from 52-Week High
            val h52First = conditionConfig.downFrom52WHighRules.firstOrNull { it.enabled }
                ?: defaultDown52WHighRules().first()
            ConditionSectionCard(
                title = "5. Down from 52-Week High",
                subtitle = "${h52First.timeframe.compactLabel()} • ${h52First.operator.symbol} ${formatCompactNumber(h52First.thresholdPercent)}%",
                enabled = conditionConfig.downFrom52WHighEnabled,
                onToggleEnabled = { enabled ->
                    onUpdateConditionConfig { it.copy(downFrom52WHighEnabled = enabled) }
                },
                joinOperator = conditionConfig.downFrom52WHighJoin,
                onToggleJoin = {
                    onUpdateConditionConfig { it.copy(downFrom52WHighJoin = it.downFrom52WHighJoin.toggle()) }
                },
                initialExpanded = false,
                testTag = "condition_card_52w_high"
            ) {
                Week52SectionEditor(
                    isDownFromHigh = true,
                    cfg = conditionConfig,
                    onUpdate = onUpdateConditionConfig
                )
            }

            // 6. Up from 52-Week Low
            val l52First = conditionConfig.upFrom52WLowRules.firstOrNull { it.enabled }
                ?: defaultUp52WLowRules().first()
            ConditionSectionCard(
                title = "6. Up from 52-Week Low",
                subtitle = "${l52First.timeframe.compactLabel()} • ${l52First.operator.symbol} ${formatCompactNumber(l52First.thresholdPercent)}%",
                enabled = conditionConfig.upFrom52WLowEnabled,
                onToggleEnabled = { enabled ->
                    onUpdateConditionConfig { it.copy(upFrom52WLowEnabled = enabled) }
                },
                joinOperator = conditionConfig.upFrom52WLowJoin,
                onToggleJoin = {
                    onUpdateConditionConfig { it.copy(upFrom52WLowJoin = it.upFrom52WLowJoin.toggle()) }
                },
                initialExpanded = false,
                testTag = "condition_card_52w_low"
            ) {
                Week52SectionEditor(
                    isDownFromHigh = false,
                    cfg = conditionConfig,
                    onUpdate = onUpdateConditionConfig
                )
            }

            // 7. Price / Moving Average
            val activePmaCount = conditionConfig.priceVsMaRules.count { it.enabled }
            ConditionSectionCard(
                title = "7. Price / Moving Average",
                subtitle = "$activePmaCount rule(s) • Close >/< (EMA/SMA x) * y",
                enabled = conditionConfig.priceVsMaEnabled,
                onToggleEnabled = { enabled ->
                    onUpdateConditionConfig { it.copy(priceVsMaEnabled = enabled) }
                },
                joinOperator = conditionConfig.priceVsMaJoin,
                onToggleJoin = {
                    onUpdateConditionConfig { it.copy(priceVsMaJoin = it.priceVsMaJoin.toggle()) }
                },
                initialExpanded = false,
                testTag = "condition_card_price_vs_ma"
            ) {
                PriceVsMaSectionEditor(
                    cfg = conditionConfig,
                    onUpdate = onUpdateConditionConfig
                )
            }

            // 8. EMA / SMA Crossover
            val activeMacCount = conditionConfig.maCrossRules.count { it.enabled }
            ConditionSectionCard(
                title = "8. EMA / SMA Crossover",
                subtitle = "$activeMacCount rule(s) • (EMA/SMA x) >/< (EMA/SMA y)",
                enabled = conditionConfig.maCrossEnabled,
                onToggleEnabled = { enabled ->
                    onUpdateConditionConfig { it.copy(maCrossEnabled = enabled) }
                },
                joinOperator = conditionConfig.maCrossJoin,
                onToggleJoin = {
                    onUpdateConditionConfig { it.copy(maCrossJoin = it.maCrossJoin.toggle()) }
                },
                initialExpanded = false,
                testTag = "condition_card_ma_cross"
            ) {
                MaCrossSectionEditor(
                    cfg = conditionConfig,
                    onUpdate = onUpdateConditionConfig
                )
            }

            // 9. Price Indicators
            val activePiCount = conditionConfig.priceIndicatorRules.count { it.enabled }
            ConditionSectionCard(
                title = "9. Price Indicators",
                subtitle = "$activePiCount rule(s) • ${if (conditionConfig.priceIndicatorsIncludeIncomplete) "Live" else "Completed"} candles",
                enabled = conditionConfig.priceIndicatorsEnabled,
                onToggleEnabled = { enabled ->
                    onUpdateConditionConfig { it.copy(priceIndicatorsEnabled = enabled) }
                },
                joinOperator = conditionConfig.priceIndicatorsJoin,
                onToggleJoin = {
                    onUpdateConditionConfig { it.copy(priceIndicatorsJoin = it.priceIndicatorsJoin.toggle()) }
                },
                initialExpanded = false,
                collapseTestTag = "price_indicators_collapse_toggle",
                testTag = "condition_card_price_indicators"
            ) {
                PriceIndicatorsSectionEditor(
                    cfg = conditionConfig,
                    onUpdate = onUpdateConditionConfig
                )
            }

            // 10. Shareholding QoQ (FII%, DII%, PR%, F%)
            val activeShQoqCount = conditionConfig.shareholdingQoqRules.count { it.enabled }
            val shQoqModeLabel = when (conditionConfig.shareholdingQoqMatchMode) {
                ConditionMatchMode.ALL -> "Match ALL"
                ConditionMatchMode.ANY -> "Match ANY"
                ConditionMatchMode.AT_LEAST_N -> "Any ${conditionConfig.shareholdingQoqMinMatchCount.coerceIn(1, activeShQoqCount.coerceAtLeast(1))} of $activeShQoqCount"
            }
            val pdfSubtitle = when {
                activeShQoqCount > 0 -> "$activeShQoqCount metric(s) • $shQoqModeLabel"
                conditionConfig.shareholdingPdfOperator == PdfComparisonOperator.GREATER_THAN_OR_EQUAL &&
                    abs(conditionConfig.shareholdingPdfThresholdPct) < 1e-6 ->
                    "Latest Qtr PDF ≥ Prev Qtr PDF (F% ≥ 0%)"
                else ->
                    "F% ${conditionConfig.shareholdingPdfOperator.symbol} ${formatCompactPdfThreshold(conditionConfig.shareholdingPdfThresholdPct)}%"
            }
            ConditionSectionCard(
                title = "10. Shareholding QoQ (FII, DII, PR, F%)",
                subtitle = pdfSubtitle,
                enabled = conditionConfig.shareholdingPdfEnabled,
                onToggleEnabled = { enabled ->
                    onUpdateConditionConfig { cfg ->
                        val base = cfg.shareholdingQoqRules.ifEmpty { defaultShareholdingQoqRules() }
                        val ensuredRules = if (enabled && base.none { it.enabled }) {
                            base.map { r ->
                                if (r.metric == ShareholdingQoqMetric.PDF_F_PCT) {
                                    r.copy(
                                        operator = cfg.shareholdingPdfOperator,
                                        thresholdPct = cfg.shareholdingPdfThresholdPct,
                                        enabled = true
                                    )
                                } else r
                            }
                        } else {
                            base
                        }
                        cfg.copy(
                            shareholdingPdfEnabled = enabled,
                            shareholdingQoqRules = ensuredRules
                        )
                    }
                },
                joinOperator = conditionConfig.shareholdingPdfJoin,
                onToggleJoin = {
                    onUpdateConditionConfig { it.copy(shareholdingPdfJoin = it.shareholdingPdfJoin.toggle()) }
                },
                initialExpanded = false,
                testTag = "condition_card_shareholding_pdf"
            ) {
                ShareholdingPdfSectionEditor(
                    cfg = conditionConfig,
                    onUpdate = onUpdateConditionConfig
                )
            }

            // 11. Multi-Period Returns (RS)
            val activeReturnCount = conditionConfig.returnPeriodRules.count { it.enabled }
            val returnModeLabel = when (conditionConfig.returnPeriodMatchMode) {
                ConditionMatchMode.ALL -> "Match ALL"
                ConditionMatchMode.ANY -> "Match ANY"
                ConditionMatchMode.AT_LEAST_N -> "Any ${conditionConfig.returnPeriodMinMatchCount.coerceIn(1, activeReturnCount.coerceAtLeast(1))} of $activeReturnCount"
            }
            val returnSubtitle = if (activeReturnCount == 0) {
                "1D% to 5Y% returns • Select conditions below"
            } else {
                "$activeReturnCount period(s) • $returnModeLabel"
            }
            ConditionSectionCard(
                title = "11. Multi-Period Returns (RS)",
                subtitle = returnSubtitle,
                enabled = conditionConfig.returnPeriodEnabled,
                onToggleEnabled = { enabled ->
                    onUpdateConditionConfig { cfg ->
                        val ensuredRules = if (enabled && cfg.returnPeriodRules.none { it.enabled }) {
                            val base = cfg.returnPeriodRules.ifEmpty { defaultReturnPeriodRules() }
                            base.map { r -> if (r.period == ReturnPeriod.M1) r.copy(enabled = true) else r }
                        } else {
                            cfg.returnPeriodRules.ifEmpty { defaultReturnPeriodRules() }
                        }
                        cfg.copy(
                            returnPeriodEnabled = enabled,
                            returnPeriodRules = ensuredRules
                        )
                    }
                },
                joinOperator = conditionConfig.returnPeriodJoin,
                onToggleJoin = {
                    onUpdateConditionConfig { it.copy(returnPeriodJoin = it.returnPeriodJoin.toggle()) }
                },
                initialExpanded = false,
                testTag = "condition_card_return_periods"
            ) {
                ReturnPeriodSectionEditor(
                    cfg = conditionConfig,
                    onUpdate = onUpdateConditionConfig
                )
            }

            // 12. Margin Score (MS)
            val activeMarginCount = conditionConfig.marginScoreRules.count { it.enabled }
            val marginModeLabel = when (conditionConfig.marginScoreMatchMode) {
                ConditionMatchMode.ALL -> "Match ALL"
                ConditionMatchMode.ANY -> "Match ANY"
                ConditionMatchMode.AT_LEAST_N -> "Any ${conditionConfig.marginScoreMinMatchCount.coerceIn(1, activeMarginCount.coerceAtLeast(1))} of $activeMarginCount"
            }
            val marginSubtitle = if (activeMarginCount == 0) {
                "MS, OPM%, NPM%, EBITDA%, Margin Δ%"
            } else {
                "$activeMarginCount metric(s) • $marginModeLabel"
            }
            ConditionSectionCard(
                title = "12. Margin Score (MS)",
                subtitle = marginSubtitle,
                enabled = conditionConfig.marginScoreEnabled,
                onToggleEnabled = { enabled ->
                    onUpdateConditionConfig { cfg ->
                        val base = cfg.marginScoreRules.ifEmpty { defaultMarginScoreRules() }
                        val ensuredRules = if (enabled && base.none { it.enabled }) {
                            base.map { r ->
                                if (r.metric == MarginFilterMetric.MARGIN_SCORE) r.copy(enabled = true) else r
                            }
                        } else {
                            base
                        }
                        cfg.copy(
                            marginScoreEnabled = enabled,
                            marginScoreRules = ensuredRules
                        )
                    }
                },
                joinOperator = conditionConfig.marginScoreJoin,
                onToggleJoin = {
                    onUpdateConditionConfig { it.copy(marginScoreJoin = it.marginScoreJoin.toggle()) }
                },
                initialExpanded = false,
                testTag = "condition_card_margin_score"
            ) {
                MarginScoreSectionEditor(
                    cfg = conditionConfig,
                    onUpdate = onUpdateConditionConfig
                )
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))

            // Save Actions
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        focusManager.clearFocus(force = true)
                        onSaveAsNew()
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                        .testTag("sheet_save_as_new_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.BookmarkAdd,
                        contentDescription = null,
                        modifier = Modifier.size(17.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Save as New", maxLines = 1)
                }
                Button(
                    onClick = {
                        focusManager.clearFocus(force = true)
                        onSaveCurrent(editedName)
                        onDismiss()
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                        .testTag("sheet_save_screener_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Save,
                        contentDescription = null,
                        modifier = Modifier.size(17.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Save", maxLines = 1)
                }
            }
        }
    }
}

private fun ConditionLogic.toggle(): ConditionLogic =
    if (this == ConditionLogic.AND) ConditionLogic.OR else ConditionLogic.AND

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

@Composable
private fun ConditionSectionCard(
    title: String,
    subtitle: String,
    enabled: Boolean,
    onToggleEnabled: (Boolean) -> Unit,
    joinOperator: ConditionLogic?,
    onToggleJoin: (() -> Unit)?,
    initialExpanded: Boolean,
    collapseTestTag: String? = null,
    testTag: String,
    content: @Composable () -> Unit
) {
    val marketColors = LocalMarketColors.current
    var expanded by remember(testTag) { mutableStateOf(initialExpanded) }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (enabled) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.14f)
        } else {
            MaterialTheme.colorScheme.surface
        },
        border = BorderStroke(
            width = if (enabled) 1.25.dp else 1.dp,
            color = if (enabled) MaterialTheme.colorScheme.primary.copy(alpha = 0.65f) else marketColors.cardBorder
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag)
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .weight(1f)
                        .clickable { expanded = !expanded }
                        .testTag(collapseTestTag ?: "${testTag}_collapse_toggle")
                ) {
                    Icon(
                        imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = if (expanded) "Collapse $title" else "Expand $title",
                        tint = marketColors.subtleText,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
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
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (joinOperator != null && onToggleJoin != null) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
                            onClick = onToggleJoin,
                            modifier = Modifier
                                .height(24.dp)
                                .semantics { selected = joinOperator == ConditionLogic.AND }
                                .testTag("${testTag}_join")
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(horizontal = 8.dp)
                            ) {
                                Text(
                                    text = joinOperator.shortLabel,
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                    Switch(
                        checked = enabled,
                        onCheckedChange = { checked ->
                            onToggleEnabled(checked)
                            if (checked) expanded = true
                        },
                        modifier = Modifier.testTag("${testTag}_switch")
                    )
                }
            }

            AnimatedVisibility(visible = expanded) {
                Column(modifier = Modifier.padding(top = 8.dp)) {
                    content()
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
            byMetric[metric] ?: defaults.getValue(metric)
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
                                else byMetric[m] ?: defaults.getValue(m)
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
