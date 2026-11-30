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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.ConditionLogic
import com.example.domain.model.ConditionMatchMode
import com.example.domain.model.FundamentalQualityTier
import com.example.domain.model.MaCrossConditionRule
import com.example.domain.model.MarketCapMinFilter
import com.example.domain.model.MovingAverageCrossPair
import com.example.domain.model.MovingAveragePeriod
import com.example.domain.model.MovingAverageType
import com.example.domain.model.PriceComparisonOperator
import com.example.domain.model.PriceIndicatorConditionRule
import com.example.domain.model.PriceIndicatorLookback
import com.example.domain.model.PriceIndicatorOperand
import com.example.domain.model.PriceIndicatorSource
import com.example.domain.model.PriceIndicatorTimeframe
import com.example.domain.model.PriceMaOperand
import com.example.domain.model.PriceVsMaConditionRule
import com.example.domain.model.ScoreRating
import com.example.domain.model.ScreenerConditionConfig
import com.example.domain.model.TechnicalScoreConditionRule
import com.example.domain.model.VolumeConditionRule
import com.example.domain.model.defaultPriceIndicatorRules
import com.example.ui.theme.LocalMarketColors
import java.util.Locale

private val conditionTimeframes = ChartTimeframe.entries.filter { it != ChartTimeframe.M1 }
private val technicalScoreOptions = ScoreRating.entries
private val technicalMinScoreThresholds = listOf(50, 60, 70, 75)
private val volumeCandlesAgoPresets = listOf(0, 1, 2, 3, 4, 5, 10, 20)
private val volumeSmaPeriodPresets = listOf(1, 5, 10, 20, 50)
private val volumeMultiplierPresets = listOf(1.0, 1.5, 2.0, 3.0, 4.0, 5.0)
private val priceMaPeriodPresets = listOf(1, 2, 3, 5, 9, 10, 20, 30, 50, 100, 200)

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
    onDeleteCustom: (() -> Unit)? = null
) {
    var editedName by remember(activeScreenerName, isCustomScreener) {
        mutableStateOf(activeScreenerName)
    }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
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
                    modifier = Modifier.weight(1f)
                )
                if (isCustomScreener && onDeleteCustom != null) {
                    IconButton(
                        onClick = {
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
                    onClick = onResetDefault,
                    modifier = Modifier.testTag("reset_filters_button")
                ) {
                    Text("Reset")
                }
            }

            if (isCustomScreener) {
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

            // Compact Overall Match Mode Control: Match ALL / Match ANY / At least N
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

            // 1. Market Cap: Market Cap > ₹1,000 Cr only
            ConditionSectionCard(
                title = "1. Market Cap",
                subtitle = "Market Cap > ₹1,000 Cr",
                enabled = conditionConfig.marketCapEnabled && conditionConfig.marketCapMin != MarketCapMinFilter.ALL,
                onToggleEnabled = { enabled ->
                    onUpdateConditionConfig {
                        it.copy(
                            marketCapEnabled = enabled,
                            marketCapMin = MarketCapMinFilter.ABOVE_1000_CR,
                            marketCapCategories = emptyList()
                        )
                    }
                },
                joinOperator = null,
                onToggleJoin = null,
                testTag = "condition_card_market_cap"
            ) {
                val mcapSelected = conditionConfig.marketCapEnabled &&
                    conditionConfig.marketCapMin != MarketCapMinFilter.ALL
                CompactSelectableChip(
                    selected = mcapSelected,
                    onClick = {
                        onUpdateConditionConfig { cfg ->
                            val currentlyActive = cfg.marketCapEnabled && cfg.marketCapMin != MarketCapMinFilter.ALL
                            cfg.copy(
                                marketCapEnabled = !currentlyActive,
                                marketCapMin = MarketCapMinFilter.ABOVE_1000_CR,
                                marketCapCategories = emptyList()
                            )
                        }
                    },
                    label = "Market Cap > ₹1,000 Cr",
                    modifier = Modifier.testTag("mcap_min_above_1000_cr")
                )
            }

            // 2. Volume (Surge thresholds + per-rule timeframe & Match ALL/ANY/N)
            ConditionSectionCard(
                title = "2. Volume",
                subtitle = "Current Candle Vol > (N Candles Ago Vol SMA × X)",
                enabled = conditionConfig.volumeEnabled,
                onToggleEnabled = { enabled ->
                    onUpdateConditionConfig { it.copy(volumeEnabled = enabled) }
                },
                joinOperator = conditionConfig.volumeJoin,
                onToggleJoin = {
                    onUpdateConditionConfig {
                        it.copy(
                            volumeEnabled = true,
                            volumeJoin = it.volumeJoin.toggled()
                        )
                    }
                },
                testTag = "condition_card_volume"
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    conditionConfig.volumeRules.forEachIndexed { idx, rule ->
                        if (idx > 0) {
                            OperatorConnectorRow(
                                operator = rule.joinOperator,
                                onToggle = {
                                    onUpdateConditionConfig { cfg ->
                                        cfg.copy(
                                            volumeEnabled = true,
                                            volumeRulesMatchMode = null,
                                            volumeRules = cfg.volumeRules.map { r ->
                                                if (r.id == rule.id) r.copy(joinOperator = r.joinOperator.toggled()) else r
                                            }
                                        )
                                    }
                                },
                                testTag = "vol_rule_join_${rule.id}"
                            )
                        }
                        VolumeRuleCard(
                            rule = rule,
                            canRemove = conditionConfig.volumeRules.size > 1,
                            onToggleRule = {
                                onUpdateConditionConfig { cfg ->
                                    cfg.copy(
                                        volumeEnabled = true,
                                        volumeRules = cfg.volumeRules.map { r ->
                                            if (r.id == rule.id) r.copy(enabled = !r.enabled) else r
                                        }
                                    )
                                }
                            },
                            onChangeTimeframe = { tf ->
                                onUpdateConditionConfig { cfg ->
                                    cfg.copy(
                                        volumeEnabled = true,
                                        volumeRules = cfg.volumeRules.map { r ->
                                            if (r.id == rule.id) r.copy(timeframe = tf, enabled = true) else r
                                        }
                                    )
                                }
                            },
                            onChangeCandlesAgo = { n ->
                                onUpdateConditionConfig { cfg ->
                                    cfg.copy(
                                        volumeEnabled = true,
                                        volumeRules = cfg.volumeRules.map { r ->
                                            if (r.id == rule.id) r.copy(candlesAgo = n.coerceIn(0, 500), enabled = true) else r
                                        }
                                    )
                                }
                            },
                            onChangeSmaPeriod = { p ->
                                onUpdateConditionConfig { cfg ->
                                    cfg.copy(
                                        volumeEnabled = true,
                                        volumeRules = cfg.volumeRules.map { r ->
                                            if (r.id == rule.id) r.copy(smaPeriod = p.coerceIn(1, 500), enabled = true) else r
                                        }
                                    )
                                }
                            },
                            onChangeMultiplier = { x ->
                                onUpdateConditionConfig { cfg ->
                                    cfg.copy(
                                        volumeEnabled = true,
                                        volumeRules = cfg.volumeRules.map { r ->
                                            if (r.id == rule.id) r.copy(multiplier = x.coerceIn(0.1, 100.0), enabled = true) else r
                                        }
                                    )
                                }
                            },
                            onRemove = {
                                onUpdateConditionConfig { cfg ->
                                    val nextRules = cfg.volumeRules.filterNot { it.id == rule.id }
                                    cfg.copy(
                                        volumeEnabled = true,
                                        volumeRules = nextRules
                                    )
                                }
                            }
                        )
                    }

                    TextButton(
                        onClick = {
                            val newId = "vol_${System.currentTimeMillis()}"
                            onUpdateConditionConfig { cfg ->
                                val nextTf = if (cfg.volumeRules.any { it.timeframe == ChartTimeframe.M15 }) {
                                    ChartTimeframe.D1
                                } else {
                                    ChartTimeframe.M15
                                }
                                cfg.copy(
                                    volumeEnabled = true,
                                    volumeRules = cfg.volumeRules + VolumeConditionRule(
                                        id = newId,
                                        candlesAgo = 1,
                                        smaPeriod = 20,
                                        multiplier = 2.0,
                                        timeframe = nextTf,
                                        joinOperator = ConditionLogic.AND,
                                        enabled = true
                                    )
                                )
                            }
                        },
                        modifier = Modifier.testTag("add_volume_rule_button")
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Add Volume Condition")
                    }
                }
            }

            // 3. Technical Score (all 5 ratings, multi-timeframe rules, Match ALL/ANY/N)
            ConditionSectionCard(
                title = "3. Technical Score",
                subtitle = "Strong Buy, Buy, Neutral, Sell, Strong Sell or ≥ threshold",
                enabled = conditionConfig.technicalScoreEnabled,
                onToggleEnabled = { enabled ->
                    onUpdateConditionConfig { it.copy(technicalScoreEnabled = enabled) }
                },
                joinOperator = conditionConfig.technicalScoreJoin,
                onToggleJoin = {
                    onUpdateConditionConfig {
                        it.copy(
                            technicalScoreEnabled = true,
                            technicalScoreJoin = it.technicalScoreJoin.toggled()
                        )
                    }
                },
                testTag = "condition_card_technical_score"
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (conditionConfig.technicalScoreRules.size > 1) {
                        val tsCount = conditionConfig.technicalScoreRules.size
                        MatchModeStepperRow(
                            label = "Match rules",
                            mode = effectiveRuleDisplayMode(
                                explicitMode = conditionConfig.technicalScoreMatchMode,
                                joinOperators = conditionConfig.technicalScoreRules.map { it.joinOperator }
                            ),
                            minCount = conditionConfig.technicalScoreMinMatchCount.coerceIn(1, tsCount),
                            maxCount = tsCount,
                            onSelectMode = { mode ->
                                onUpdateConditionConfig { cfg ->
                                    val maxN = cfg.technicalScoreRules.size.coerceAtLeast(1)
                                    val defaultN = if (mode == ConditionMatchMode.AT_LEAST_N) {
                                        cfg.technicalScoreMinMatchCount.coerceIn(if (maxN >= 2) 2 else 1, maxN)
                                    } else {
                                        cfg.technicalScoreMinMatchCount.coerceIn(1, maxN)
                                    }
                                    val syncedJoin = if (mode == ConditionMatchMode.ALL) ConditionLogic.AND else ConditionLogic.OR
                                    cfg.copy(
                                        technicalScoreEnabled = true,
                                        technicalScoreMatchMode = mode,
                                        technicalScoreMinMatchCount = defaultN,
                                        technicalScoreRules = cfg.technicalScoreRules.map { it.copy(joinOperator = syncedJoin) }
                                    )
                                }
                            },
                            onChangeMinCount = { count ->
                                onUpdateConditionConfig { cfg ->
                                    val maxN = cfg.technicalScoreRules.size.coerceAtLeast(1)
                                    cfg.copy(
                                        technicalScoreEnabled = true,
                                        technicalScoreMatchMode = ConditionMatchMode.AT_LEAST_N,
                                        technicalScoreMinMatchCount = count.coerceIn(1, maxN)
                                    )
                                }
                            },
                            testTagPrefix = "ts_rules"
                        )
                    }

                    conditionConfig.technicalScoreRules.forEachIndexed { idx, rule ->
                        if (idx > 0) {
                            OperatorConnectorRow(
                                operator = rule.joinOperator,
                                onToggle = {
                                    onUpdateConditionConfig { cfg ->
                                        cfg.copy(
                                            technicalScoreEnabled = true,
                                            technicalScoreMatchMode = null,
                                            technicalScoreRules = cfg.technicalScoreRules.map { r ->
                                                if (r.id == rule.id) r.copy(joinOperator = r.joinOperator.toggled()) else r
                                            }
                                        )
                                    }
                                },
                                testTag = "ts_rule_join_${rule.id}"
                            )
                        }
                        TechnicalScoreRuleCard(
                            rule = rule,
                            canRemove = conditionConfig.technicalScoreRules.size > 1,
                            onChangeTimeframe = { tf ->
                                onUpdateConditionConfig { cfg ->
                                    cfg.copy(
                                        technicalScoreEnabled = true,
                                        technicalScoreRules = cfg.technicalScoreRules.map { r ->
                                            if (r.id == rule.id) r.copy(timeframe = tf) else r
                                        }
                                    )
                                }
                            },
                            onToggleRating = { rating ->
                                onUpdateConditionConfig { cfg ->
                                    cfg.copy(
                                        technicalScoreEnabled = true,
                                        technicalScoreRules = cfg.technicalScoreRules.map { r ->
                                            if (r.id == rule.id) {
                                                val updated = if (rating in r.ratings) {
                                                    val remaining = r.ratings - rating
                                                    remaining.ifEmpty { listOf(rating) }
                                                } else {
                                                    r.ratings + rating
                                                }
                                                r.copy(ratings = updated, minScore = null)
                                            } else r
                                        }
                                    )
                                }
                            },
                            onSelectMinScore = { threshold ->
                                onUpdateConditionConfig { cfg ->
                                    cfg.copy(
                                        technicalScoreEnabled = true,
                                        technicalScoreRules = cfg.technicalScoreRules.map { r ->
                                            if (r.id == rule.id) {
                                                val nextMin = if (r.minScore == threshold) null else threshold
                                                r.copy(minScore = nextMin)
                                            } else r
                                        }
                                    )
                                }
                            },
                            onRemove = {
                                onUpdateConditionConfig { cfg ->
                                    val nextRules = cfg.technicalScoreRules.filterNot { it.id == rule.id }
                                    val maxN = nextRules.size.coerceAtLeast(1)
                                    cfg.copy(
                                        technicalScoreEnabled = true,
                                        technicalScoreMinMatchCount = cfg.technicalScoreMinMatchCount.coerceIn(1, maxN),
                                        technicalScoreRules = nextRules
                                    )
                                }
                            }
                        )
                    }

                    TextButton(
                        onClick = {
                            val newId = "ts_${System.currentTimeMillis()}"
                            onUpdateConditionConfig { cfg ->
                                val nextTf = if (cfg.technicalScoreRules.any { it.timeframe == ChartTimeframe.D1 }) {
                                    ChartTimeframe.M5
                                } else {
                                    ChartTimeframe.D1
                                }
                                cfg.copy(
                                    technicalScoreEnabled = true,
                                    technicalScoreRules = cfg.technicalScoreRules + TechnicalScoreConditionRule(
                                        id = newId,
                                        timeframe = nextTf,
                                        ratings = listOf(ScoreRating.BUY, ScoreRating.STRONG_BUY),
                                        minScore = 70,
                                        joinOperator = ConditionLogic.OR
                                    )
                                )
                            }
                        },
                        modifier = Modifier.testTag("add_ts_rule_button")
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Add Timeframe Condition")
                    }
                }
            }

            // 4. Fundamental Score: Above Average OR Good OR Very Good OR Excellent
            ConditionSectionCard(
                title = "4. Fundamental Score",
                subtitle = "QoQ, Q(YoY), TTM, Y(YoY)",
                enabled = conditionConfig.fundamentalScoreEnabled,
                onToggleEnabled = { enabled ->
                    onUpdateConditionConfig { it.copy(fundamentalScoreEnabled = enabled) }
                },
                joinOperator = conditionConfig.fundamentalScoreJoin,
                onToggleJoin = {
                    onUpdateConditionConfig {
                        it.copy(
                            fundamentalScoreEnabled = true,
                            fundamentalScoreJoin = it.fundamentalScoreJoin.toggled()
                        )
                    }
                },
                testTag = "condition_card_fundamental_score"
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    val fsActiveMode = conditionConfig.fundamentalMatchMode ?: if (conditionConfig.fundamentalInnerJoin == ConditionLogic.AND) {
                        ConditionMatchMode.ALL
                    } else {
                        ConditionMatchMode.ANY
                    }
                    val fsMax = conditionConfig.fundamentalTiers.size.coerceAtLeast(1)
                    MatchModeStepperRow(
                        label = "Match tiers",
                        mode = fsActiveMode,
                        minCount = conditionConfig.fundamentalMinMatchCount.coerceIn(1, fsMax),
                        maxCount = fsMax,
                        onSelectMode = { mode ->
                            onUpdateConditionConfig { cfg ->
                                val maxN = cfg.fundamentalTiers.size.coerceAtLeast(1)
                                cfg.copy(
                                    fundamentalScoreEnabled = true,
                                    fundamentalInnerJoin = if (mode == ConditionMatchMode.ALL) ConditionLogic.AND else ConditionLogic.OR,
                                    fundamentalMatchMode = mode,
                                    fundamentalMinMatchCount = cfg.fundamentalMinMatchCount.coerceIn(1, maxN)
                                )
                            }
                        },
                        onChangeMinCount = { count ->
                            onUpdateConditionConfig { cfg ->
                                val maxN = cfg.fundamentalTiers.size.coerceAtLeast(1)
                                cfg.copy(
                                    fundamentalScoreEnabled = true,
                                    fundamentalInnerJoin = ConditionLogic.OR,
                                    fundamentalMatchMode = ConditionMatchMode.AT_LEAST_N,
                                    fundamentalMinMatchCount = count.coerceIn(1, maxN)
                                )
                            }
                        },
                        testTagPrefix = "fs_tiers"
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        FundamentalQualityTier.entries.forEach { tier ->
                            val selected = tier in conditionConfig.fundamentalTiers
                            CompactSelectableChip(
                                selected = selected,
                                onClick = {
                                    onUpdateConditionConfig { cfg ->
                                        val next = if (tier in cfg.fundamentalTiers) {
                                            (cfg.fundamentalTiers - tier).ifEmpty { listOf(tier) }
                                        } else {
                                            cfg.fundamentalTiers + tier
                                        }
                                        cfg.copy(
                                            fundamentalScoreEnabled = true,
                                            fundamentalTiers = next,
                                            fundamentalMinMatchCount = cfg.fundamentalMinMatchCount.coerceIn(1, next.size.coerceAtLeast(1))
                                        )
                                    }
                                },
                                label = tier.label,
                                modifier = Modifier.testTag("fs_tier_${tier.name.lowercase()}")
                            )
                        }
                    }
                }
            }

            // 5. Down from 52-Week High: > 5%
            ConditionSectionCard(
                title = "5. Down from 52-Week High",
                subtitle = "> 5% below 52W High",
                enabled = conditionConfig.downFrom52WHighEnabled,
                onToggleEnabled = { enabled ->
                    onUpdateConditionConfig { it.copy(downFrom52WHighEnabled = enabled) }
                },
                joinOperator = conditionConfig.downFrom52WHighJoin,
                onToggleJoin = {
                    onUpdateConditionConfig {
                        it.copy(
                            downFrom52WHighEnabled = true,
                            downFrom52WHighJoin = it.downFrom52WHighJoin.toggled()
                        )
                    }
                },
                testTag = "condition_card_down_52w_high"
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    StaticRuleBadge(
                        text = "Down from 52W High > 5%",
                        active = conditionConfig.downFrom52WHighEnabled
                    )
                    TimeframeDropdownChip(
                        selected = conditionConfig.downFrom52WHighTimeframe,
                        onSelect = { tf ->
                            onUpdateConditionConfig {
                                it.copy(downFrom52WHighEnabled = true, downFrom52WHighTimeframe = tf)
                            }
                        },
                        testTag = "down_52w_high_tf"
                    )
                }
            }

            // 6. Up from 52-Week Low: > 15%
            ConditionSectionCard(
                title = "6. Up from 52-Week Low",
                subtitle = "> 15% above 52W Low",
                enabled = conditionConfig.upFrom52WLowEnabled,
                onToggleEnabled = { enabled ->
                    onUpdateConditionConfig { it.copy(upFrom52WLowEnabled = enabled) }
                },
                joinOperator = conditionConfig.upFrom52WLowJoin,
                onToggleJoin = {
                    onUpdateConditionConfig {
                        it.copy(
                            upFrom52WLowEnabled = true,
                            upFrom52WLowJoin = it.upFrom52WLowJoin.toggled()
                        )
                    }
                },
                testTag = "condition_card_up_52w_low"
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    StaticRuleBadge(
                        text = "Up from 52W Low > 15%",
                        active = conditionConfig.upFrom52WLowEnabled
                    )
                    TimeframeDropdownChip(
                        selected = conditionConfig.upFrom52WLowTimeframe,
                        onSelect = { tf ->
                            onUpdateConditionConfig {
                                it.copy(upFrom52WLowEnabled = true, upFrom52WLowTimeframe = tf)
                            }
                        },
                        testTag = "up_52w_low_tf"
                    )
                }
            }

            // 7. Price / Moving Average (Current Close / EMA(N) / SMA(N) > Previous Close / EMA(N) / SMA(N))
            ConditionSectionCard(
                title = "7. Price / Moving Average",
                subtitle = "Current Close / EMA(N) / SMA(N) > Previous Close / EMA(N) / SMA(N)",
                enabled = conditionConfig.priceVsMaEnabled,
                onToggleEnabled = { enabled ->
                    onUpdateConditionConfig { it.copy(priceVsMaEnabled = enabled) }
                },
                joinOperator = conditionConfig.priceVsMaJoin,
                onToggleJoin = {
                    onUpdateConditionConfig {
                        it.copy(
                            priceVsMaEnabled = true,
                            priceVsMaJoin = it.priceVsMaJoin.toggled()
                        )
                    }
                },
                testTag = "condition_card_price_vs_ma"
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    conditionConfig.priceVsMaRules.forEachIndexed { idx, rule ->
                        if (idx > 0) {
                            OperatorConnectorRow(
                                operator = rule.joinOperator,
                                onToggle = {
                                    onUpdateConditionConfig { cfg ->
                                        cfg.copy(
                                            priceVsMaEnabled = true,
                                            priceVsMaMatchMode = null,
                                            priceVsMaRules = cfg.priceVsMaRules.map { r ->
                                                if (r.id == rule.id) r.copy(joinOperator = r.joinOperator.toggled()) else r
                                            }
                                        )
                                    }
                                },
                                testTag = "pma_rule_join_${rule.id}"
                            )
                        }
                        PriceVsMaRuleCard(
                            rule = rule,
                            canRemove = conditionConfig.priceVsMaRules.size > 1,
                            onToggleEnabled = {
                                onUpdateConditionConfig { cfg ->
                                    cfg.copy(
                                        priceVsMaEnabled = true,
                                        priceVsMaRules = cfg.priceVsMaRules.map { r ->
                                            if (r.id == rule.id) r.copy(enabled = !r.enabled) else r
                                        }
                                    )
                                }
                            },
                            onChangeTimeframe = { tf ->
                                onUpdateConditionConfig { cfg ->
                                    cfg.copy(
                                        priceVsMaEnabled = true,
                                        priceVsMaRules = cfg.priceVsMaRules.map { r ->
                                            if (r.id == rule.id) r.copy(timeframe = tf, enabled = true) else r
                                        }
                                    )
                                }
                            },
                            onChangeMaType = { type ->
                                onUpdateConditionConfig { cfg ->
                                    cfg.copy(
                                        priceVsMaEnabled = true,
                                        priceVsMaRules = cfg.priceVsMaRules.map { r ->
                                            if (r.id == rule.id) r.copy(maType = type, enabled = true) else r
                                        }
                                    )
                                }
                            },
                            onChangePeriod = { n ->
                                onUpdateConditionConfig { cfg ->
                                    cfg.copy(
                                        priceVsMaEnabled = true,
                                        priceVsMaRules = cfg.priceVsMaRules.map { r ->
                                            if (r.id == rule.id) r.copy(period = n.coerceIn(1, 500), enabled = true) else r
                                        }
                                    )
                                }
                            },
                            onChangeLeftOperand = { left ->
                                onUpdateConditionConfig { cfg ->
                                    cfg.copy(
                                        priceVsMaEnabled = true,
                                        priceVsMaRules = cfg.priceVsMaRules.map { r ->
                                            if (r.id == rule.id) {
                                                val safeRight = if (left == PriceMaOperand.CURRENT_MA && r.rightOperand == PriceMaOperand.CURRENT_MA) {
                                                    PriceMaOperand.PREVIOUS_MA
                                                } else {
                                                    r.rightOperand
                                                }
                                                r.copy(leftOperand = left, rightOperand = safeRight, enabled = true)
                                            } else r
                                        }
                                    )
                                }
                            },
                            onChangeRightOperand = { right ->
                                onUpdateConditionConfig { cfg ->
                                    cfg.copy(
                                        priceVsMaEnabled = true,
                                        priceVsMaRules = cfg.priceVsMaRules.map { r ->
                                            if (r.id == rule.id) r.copy(rightOperand = right, enabled = true) else r
                                        }
                                    )
                                }
                            },
                            onRemove = {
                                onUpdateConditionConfig { cfg ->
                                    val nextRules = cfg.priceVsMaRules.filterNot { it.id == rule.id }
                                    cfg.copy(
                                        priceVsMaEnabled = true,
                                        priceVsMaRules = nextRules
                                    )
                                }
                            }
                        )
                    }

                    TextButton(
                        onClick = {
                            val newId = "pma_${System.currentTimeMillis()}"
                            onUpdateConditionConfig { cfg ->
                                val nextTf = if (cfg.priceVsMaRules.any { it.timeframe == ChartTimeframe.M15 }) {
                                    ChartTimeframe.D1
                                } else {
                                    ChartTimeframe.M15
                                }
                                cfg.copy(
                                    priceVsMaEnabled = true,
                                    priceVsMaRules = cfg.priceVsMaRules + PriceVsMaConditionRule(
                                        id = newId,
                                        timeframe = nextTf,
                                        maType = MovingAverageType.SMA,
                                        period = 20,
                                        leftOperand = PriceMaOperand.CURRENT_MA,
                                        rightOperand = PriceMaOperand.PREVIOUS_MA,
                                        joinOperator = ConditionLogic.AND,
                                        enabled = true
                                    )
                                )
                            }
                        },
                        modifier = Modifier.testTag("add_price_ma_rule_button")
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Add Price / MA Condition")
                    }
                }
            }

            // 8. EMA / SMA Crossovers (5>10, 10>20, 20>30, 30>50, 50>100, 100>200...)
            ConditionSectionCard(
                title = "8. EMA / SMA Crossover",
                subtitle = "e.g. EMA 5 > 10, EMA 10 > 20 across timeframes",
                enabled = conditionConfig.maCrossEnabled,
                onToggleEnabled = { enabled ->
                    onUpdateConditionConfig { it.copy(maCrossEnabled = enabled) }
                },
                joinOperator = conditionConfig.maCrossJoin,
                onToggleJoin = {
                    onUpdateConditionConfig {
                        it.copy(
                            maCrossEnabled = true,
                            maCrossJoin = it.maCrossJoin.toggled()
                        )
                    }
                },
                testTag = "condition_card_ma_cross"
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (conditionConfig.maCrossRules.size >= 2) {
                        val macCount = conditionConfig.maCrossRules.size
                        MatchModeStepperRow(
                            label = "Match rules",
                            mode = effectiveRuleDisplayMode(
                                explicitMode = conditionConfig.maCrossMatchMode,
                                joinOperators = conditionConfig.maCrossRules.map { it.joinOperator }
                            ),
                            minCount = conditionConfig.maCrossMinMatchCount.coerceIn(1, macCount),
                            maxCount = macCount,
                            onSelectMode = { mode ->
                                onUpdateConditionConfig { cfg ->
                                    val maxN = cfg.maCrossRules.size.coerceAtLeast(1)
                                    val defaultN = if (mode == ConditionMatchMode.AT_LEAST_N) {
                                        cfg.maCrossMinMatchCount.coerceIn(if (maxN >= 2) 2 else 1, maxN)
                                    } else {
                                        cfg.maCrossMinMatchCount.coerceIn(1, maxN)
                                    }
                                    val syncedJoin = if (mode == ConditionMatchMode.ALL) ConditionLogic.AND else ConditionLogic.OR
                                    cfg.copy(
                                        maCrossEnabled = true,
                                        maCrossMatchMode = mode,
                                        maCrossMinMatchCount = defaultN,
                                        maCrossRules = cfg.maCrossRules.map { it.copy(joinOperator = syncedJoin) }
                                    )
                                }
                            },
                            onChangeMinCount = { count ->
                                onUpdateConditionConfig { cfg ->
                                    val maxN = cfg.maCrossRules.size.coerceAtLeast(1)
                                    cfg.copy(
                                        maCrossEnabled = true,
                                        maCrossMatchMode = ConditionMatchMode.AT_LEAST_N,
                                        maCrossMinMatchCount = count.coerceIn(1, maxN)
                                    )
                                }
                            },
                            testTagPrefix = "mac_rules"
                        )
                    }

                    conditionConfig.maCrossRules.forEachIndexed { idx, rule ->
                        if (idx > 0) {
                            OperatorConnectorRow(
                                operator = rule.joinOperator,
                                onToggle = {
                                    onUpdateConditionConfig { cfg ->
                                        cfg.copy(
                                            maCrossEnabled = true,
                                            maCrossMatchMode = null,
                                            maCrossRules = cfg.maCrossRules.map { r ->
                                                if (r.id == rule.id) r.copy(joinOperator = r.joinOperator.toggled()) else r
                                            }
                                        )
                                    }
                                },
                                testTag = "mac_rule_join_${rule.id}"
                            )
                        }
                        MaCrossRuleCard(
                            rule = rule,
                            canRemove = conditionConfig.maCrossRules.size > 1,
                            onChangeTimeframe = { tf ->
                                onUpdateConditionConfig { cfg ->
                                    cfg.copy(
                                        maCrossEnabled = true,
                                        maCrossRules = cfg.maCrossRules.map { r ->
                                            if (r.id == rule.id) r.copy(timeframe = tf) else r
                                        }
                                    )
                                }
                            },
                            onChangeMaType = { type ->
                                onUpdateConditionConfig { cfg ->
                                    cfg.copy(
                                        maCrossEnabled = true,
                                        maCrossRules = cfg.maCrossRules.map { r ->
                                            if (r.id == rule.id) r.copy(maType = type) else r
                                        }
                                    )
                                }
                            },
                            onToggleInnerJoin = {
                                onUpdateConditionConfig { cfg ->
                                    cfg.copy(
                                        maCrossEnabled = true,
                                        maCrossRules = cfg.maCrossRules.map { r ->
                                            if (r.id == rule.id) {
                                                val nextJoin = r.innerJoin.toggled()
                                                r.copy(innerJoin = nextJoin, matchMode = null)
                                            } else r
                                        }
                                    )
                                }
                            },
                            onSelectInnerMatchMode = { mode ->
                                onUpdateConditionConfig { cfg ->
                                    cfg.copy(
                                        maCrossEnabled = true,
                                        maCrossRules = cfg.maCrossRules.map { r ->
                                            if (r.id == rule.id) {
                                                val maxN = r.pairs.size.coerceAtLeast(1)
                                                val defaultN = if (mode == ConditionMatchMode.AT_LEAST_N) {
                                                    r.minMatchCount.coerceIn(if (maxN >= 2) 2 else 1, maxN)
                                                } else {
                                                    r.minMatchCount.coerceIn(1, maxN)
                                                }
                                                r.copy(
                                                    innerJoin = if (mode == ConditionMatchMode.ALL) ConditionLogic.AND else ConditionLogic.OR,
                                                    matchMode = mode,
                                                    minMatchCount = defaultN
                                                )
                                            } else r
                                        }
                                    )
                                }
                            },
                            onChangeInnerMinCount = { count ->
                                onUpdateConditionConfig { cfg ->
                                    cfg.copy(
                                        maCrossEnabled = true,
                                        maCrossRules = cfg.maCrossRules.map { r ->
                                            if (r.id == rule.id) {
                                                val maxN = r.pairs.size.coerceAtLeast(1)
                                                r.copy(
                                                    innerJoin = ConditionLogic.OR,
                                                    matchMode = ConditionMatchMode.AT_LEAST_N,
                                                    minMatchCount = count.coerceIn(1, maxN)
                                                )
                                            } else r
                                        }
                                    )
                                }
                            },
                            onTogglePair = { pair ->
                                onUpdateConditionConfig { cfg ->
                                    cfg.copy(
                                        maCrossEnabled = true,
                                        maCrossRules = cfg.maCrossRules.map { r ->
                                            if (r.id == rule.id) {
                                                val next = if (pair in r.pairs) {
                                                    (r.pairs - pair).ifEmpty { listOf(pair) }
                                                } else {
                                                    r.pairs + pair
                                                }
                                                r.copy(
                                                    pairs = next,
                                                    minMatchCount = r.minMatchCount.coerceIn(1, next.size.coerceAtLeast(1))
                                                )
                                            } else r
                                        }
                                    )
                                }
                            },
                            onRemove = {
                                onUpdateConditionConfig { cfg ->
                                    val nextRules = cfg.maCrossRules.filterNot { it.id == rule.id }
                                    val maxN = nextRules.size.coerceAtLeast(1)
                                    cfg.copy(
                                        maCrossEnabled = true,
                                        maCrossMinMatchCount = cfg.maCrossMinMatchCount.coerceIn(1, maxN),
                                        maCrossRules = nextRules
                                    )
                                }
                            }
                        )
                    }

                    TextButton(
                        onClick = {
                            val newId = "mac_${System.currentTimeMillis()}"
                            onUpdateConditionConfig { cfg ->
                                val nextTf = if (cfg.maCrossRules.any { it.timeframe == ChartTimeframe.M15 }) {
                                    ChartTimeframe.D1
                                } else {
                                    ChartTimeframe.M15
                                }
                                cfg.copy(
                                    maCrossEnabled = true,
                                    maCrossRules = cfg.maCrossRules + MaCrossConditionRule(
                                        id = newId,
                                        timeframe = nextTf,
                                        maType = MovingAverageType.EMA,
                                        pairs = listOf(MovingAverageCrossPair.P5_GT_10),
                                        innerJoin = ConditionLogic.AND,
                                        joinOperator = ConditionLogic.AND
                                    )
                                )
                            }
                        },
                        modifier = Modifier.testTag("add_ma_cross_rule_button")
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Add Timeframe Rule")
                    }
                }
            }

            // 9. Price Indicators (Cash Segment Multi-Timeframe OHLC Comparisons)
            PriceIndicatorsCollapsibleSection(
                conditionConfig = conditionConfig,
                onUpdateConditionConfig = onUpdateConditionConfig
            )

            Spacer(modifier = Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onSaveAsNew,
                    modifier = Modifier
                        .weight(1f)
                        .height(42.dp)
                        .testTag("sheet_save_as_new_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.BookmarkAdd,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text("Save as New", style = MaterialTheme.typography.labelLarge)
                }
                Button(
                    onClick = {
                        onSaveCurrent(if (isCustomScreener) editedName else null)
                        onDismiss()
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(42.dp)
                        .testTag("sheet_save_screener_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Save,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text("Save", style = MaterialTheme.typography.labelLarge)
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
    testTag: String,
    content: @Composable () -> Unit
) {
    val marketColors = LocalMarketColors.current
    var expanded by remember(testTag) { mutableStateOf(true) }
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (enabled) {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
        } else {
            MaterialTheme.colorScheme.surface
        },
        border = BorderStroke(
            1.dp,
            if (enabled) MaterialTheme.colorScheme.primary.copy(alpha = 0.55f) else marketColors.cardBorder
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag)
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clickable { expanded = !expanded }
                        .padding(vertical = 2.dp)
                        .testTag("${testTag}_collapse_toggle"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = if (expanded) "Collapse $title" else "Expand $title",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = marketColors.subtleText
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (joinOperator != null && onToggleJoin != null) {
                        OperatorPill(
                            operator = joinOperator,
                            onClick = onToggleJoin,
                            testTag = "${testTag}_join"
                        )
                    }
                    Switch(
                        checked = enabled,
                        onCheckedChange = onToggleEnabled,
                        modifier = Modifier.testTag("${testTag}_switch")
                    )
                }
            }
            AnimatedVisibility(visible = expanded) {
                Column {
                    Spacer(modifier = Modifier.height(6.dp))
                    content()
                }
            }
        }
    }
}

private fun formatVolumeMultiplier(multiplier: Double): String {
    return if (multiplier % 1.0 == 0.0) {
        multiplier.toInt().toString()
    } else {
        String.format(Locale.US, "%.2f", multiplier).trimEnd('0').trimEnd('.')
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VolumeRuleCard(
    rule: VolumeConditionRule,
    canRemove: Boolean,
    onToggleRule: () -> Unit,
    onChangeTimeframe: (ChartTimeframe) -> Unit,
    onChangeCandlesAgo: (Int) -> Unit,
    onChangeSmaPeriod: (Int) -> Unit,
    onChangeMultiplier: (Double) -> Unit,
    onRemove: () -> Unit
) {
    val marketColors = LocalMarketColors.current
    var candlesAgoMenuOpen by remember { mutableStateOf(false) }
    var smaMenuOpen by remember { mutableStateOf(false) }
    var multiplierMenuOpen by remember { mutableStateOf(false) }

    var customNDialogOpen by remember { mutableStateOf(false) }
    var customNInput by remember(rule.candlesAgo) { mutableStateOf(rule.candlesAgo.toString()) }

    var customSmaDialogOpen by remember { mutableStateOf(false) }
    var customSmaInput by remember(rule.smaPeriod) { mutableStateOf(rule.smaPeriod.toString()) }

    var customXDialogOpen by remember { mutableStateOf(false) }
    var customXInput by remember(rule.multiplier) { mutableStateOf(formatVolumeMultiplier(rule.multiplier)) }

    val candlesAgoLabel = when (rule.candlesAgo) {
        0 -> "0 Candles Ago"
        1 -> "1 Candle Ago"
        else -> "${rule.candlesAgo} Candles Ago"
    }
    val summaryFormula = "${rule.timeframe.label}: Vol > ($candlesAgoLabel Vol SMA(${rule.smaPeriod}) × ${formatVolumeMultiplier(rule.multiplier)})"

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (rule.enabled) {
            MaterialTheme.colorScheme.surface
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
        },
        border = BorderStroke(
            1.dp,
            if (rule.enabled) MaterialTheme.colorScheme.primary.copy(alpha = 0.45f) else marketColors.cardBorder
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("vol_rule_card_${rule.id}")
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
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
                        .minimumInteractiveComponentSize()
                        .clickable(onClick = onToggleRule)
                        .testTag("vol_rule_toggle_${rule.id}")
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(18.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .background(
                                if (rule.enabled) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.surfaceVariant
                            )
                    ) {
                        if (rule.enabled) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(13.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = summaryFormula,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = if (rule.enabled) MaterialTheme.colorScheme.primary else marketColors.subtleText
                    )
                }
                if (canRemove) {
                    IconButton(
                        onClick = onRemove,
                        modifier = Modifier
                            .size(28.dp)
                            .testTag("vol_remove_${rule.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Remove volume condition",
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                TimeframeDropdownChip(
                    selected = rule.timeframe,
                    onSelect = onChangeTimeframe,
                    testTag = "vol_tf_${rule.id}"
                )

                // N = Candles Ago selector with stepper + custom dialog
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        onClick = { onChangeCandlesAgo((rule.candlesAgo - 1).coerceAtLeast(0)) },
                        enabled = rule.candlesAgo > 0,
                        modifier = Modifier.testTag("vol_n_minus_${rule.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Remove,
                            contentDescription = "Decrease N candles ago",
                            modifier = Modifier
                                .padding(4.dp)
                                .size(14.dp)
                        )
                    }
                    Box {
                        CompactSelectorPill(
                            text = "N = ${rule.candlesAgo} ago",
                            onClick = { candlesAgoMenuOpen = true },
                            testTag = "vol_n_value_${rule.id}"
                        )
                        DropdownMenu(
                            expanded = candlesAgoMenuOpen,
                            onDismissRequest = { candlesAgoMenuOpen = false }
                        ) {
                            volumeCandlesAgoPresets.forEach { presetN ->
                                DropdownMenuItem(
                                    text = { Text("$presetN ${if (presetN == 1) "candle" else "candles"} ago") },
                                    onClick = {
                                        candlesAgoMenuOpen = false
                                        onChangeCandlesAgo(presetN)
                                    },
                                    modifier = Modifier.testTag("vol_n_${rule.id}_$presetN")
                                )
                            }
                            DropdownMenuItem(
                                text = { Text("Custom N…") },
                                onClick = {
                                    candlesAgoMenuOpen = false
                                    customNInput = rule.candlesAgo.toString()
                                    customNDialogOpen = true
                                },
                                modifier = Modifier.testTag("vol_n_custom_${rule.id}")
                            )
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        onClick = { onChangeCandlesAgo((rule.candlesAgo + 1).coerceAtMost(500)) },
                        modifier = Modifier.testTag("vol_n_plus_${rule.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = "Increase N candles ago",
                            modifier = Modifier
                                .padding(4.dp)
                                .size(14.dp)
                        )
                    }
                }

                // Volume SMA period selector
                Box {
                    CompactSelectorPill(
                        text = "SMA(${rule.smaPeriod})",
                        onClick = { smaMenuOpen = true },
                        testTag = "vol_sma_${rule.id}"
                    )
                    DropdownMenu(
                        expanded = smaMenuOpen,
                        onDismissRequest = { smaMenuOpen = false }
                    ) {
                        volumeSmaPeriodPresets.forEach { presetP ->
                            DropdownMenuItem(
                                text = { Text("Volume SMA($presetP)") },
                                onClick = {
                                    smaMenuOpen = false
                                    onChangeSmaPeriod(presetP)
                                },
                                modifier = Modifier.testTag("vol_sma_${rule.id}_$presetP")
                            )
                        }
                        DropdownMenuItem(
                            text = { Text("Custom SMA period…") },
                            onClick = {
                                smaMenuOpen = false
                                customSmaInput = rule.smaPeriod.toString()
                                customSmaDialogOpen = true
                            },
                            modifier = Modifier.testTag("vol_sma_custom_${rule.id}")
                        )
                    }
                }

                // X = Multiplier selector with stepper + custom dialog
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        onClick = { onChangeMultiplier((rule.multiplier - 0.5).coerceAtLeast(0.5)) },
                        enabled = rule.multiplier > 0.5,
                        modifier = Modifier.testTag("vol_x_minus_${rule.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Remove,
                            contentDescription = "Decrease X multiplier",
                            modifier = Modifier
                                .padding(4.dp)
                                .size(14.dp)
                        )
                    }
                    Box {
                        CompactSelectorPill(
                            text = "× ${formatVolumeMultiplier(rule.multiplier)}",
                            onClick = { multiplierMenuOpen = true },
                            testTag = "vol_x_value_${rule.id}"
                        )
                        DropdownMenu(
                            expanded = multiplierMenuOpen,
                            onDismissRequest = { multiplierMenuOpen = false }
                        ) {
                            volumeMultiplierPresets.forEach { presetX ->
                                DropdownMenuItem(
                                    text = { Text("× ${formatVolumeMultiplier(presetX)}") },
                                    onClick = {
                                        multiplierMenuOpen = false
                                        onChangeMultiplier(presetX)
                                    },
                                    modifier = Modifier.testTag("vol_x_${rule.id}_${formatVolumeMultiplier(presetX)}")
                                )
                            }
                            DropdownMenuItem(
                                text = { Text("Custom X…") },
                                onClick = {
                                    multiplierMenuOpen = false
                                    customXInput = formatVolumeMultiplier(rule.multiplier)
                                    customXDialogOpen = true
                                },
                                modifier = Modifier.testTag("vol_x_custom_${rule.id}")
                            )
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        onClick = { onChangeMultiplier((rule.multiplier + 0.5).coerceAtMost(100.0)) },
                        modifier = Modifier.testTag("vol_x_plus_${rule.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = "Increase X multiplier",
                            modifier = Modifier
                                .padding(4.dp)
                                .size(14.dp)
                        )
                    }
                }
            }
        }
    }

    if (customNDialogOpen) {
        AlertDialog(
            onDismissRequest = { customNDialogOpen = false },
            title = { Text("Candles Ago (N)") },
            text = {
                OutlinedTextField(
                    value = customNInput,
                    onValueChange = { raw -> customNInput = raw.filter { it.isDigit() }.take(3) },
                    label = { Text("N candles ago (0, 1, 2, 3...)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.testTag("vol_n_input_${rule.id}")
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val parsed = customNInput.toIntOrNull()?.coerceIn(0, 500) ?: 0
                        customNDialogOpen = false
                        onChangeCandlesAgo(parsed)
                    },
                    modifier = Modifier.testTag("vol_n_confirm_${rule.id}")
                ) { Text("Apply") }
            },
            dismissButton = {
                TextButton(onClick = { customNDialogOpen = false }) { Text("Cancel") }
            }
        )
    }

    if (customSmaDialogOpen) {
        AlertDialog(
            onDismissRequest = { customSmaDialogOpen = false },
            title = { Text("Volume SMA Period") },
            text = {
                OutlinedTextField(
                    value = customSmaInput,
                    onValueChange = { raw -> customSmaInput = raw.filter { it.isDigit() }.take(3) },
                    label = { Text("SMA period (1–500)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.testTag("vol_sma_input_${rule.id}")
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val parsed = customSmaInput.toIntOrNull()?.coerceIn(1, 500) ?: 20
                        customSmaDialogOpen = false
                        onChangeSmaPeriod(parsed)
                    },
                    modifier = Modifier.testTag("vol_sma_confirm_${rule.id}")
                ) { Text("Apply") }
            },
            dismissButton = {
                TextButton(onClick = { customSmaDialogOpen = false }) { Text("Cancel") }
            }
        )
    }

    if (customXDialogOpen) {
        AlertDialog(
            onDismissRequest = { customXDialogOpen = false },
            title = { Text("Multiplier (X)") },
            text = {
                OutlinedTextField(
                    value = customXInput,
                    onValueChange = { raw ->
                        val filtered = buildString {
                            var hasDot = false
                            for (ch in raw) {
                                if (ch.isDigit()) append(ch)
                                else if (ch == '.' && !hasDot) {
                                    hasDot = true
                                    append(ch)
                                }
                            }
                        }.take(6)
                        customXInput = filtered
                    },
                    label = { Text("Positive multiplier (e.g. 1, 1.5, 2, 3, 4)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.testTag("vol_x_input_${rule.id}")
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val parsed = customXInput.toDoubleOrNull()?.takeIf { it > 0.0 }?.coerceIn(0.1, 100.0) ?: 2.0
                        customXDialogOpen = false
                        onChangeMultiplier(parsed)
                    },
                    modifier = Modifier.testTag("vol_x_confirm_${rule.id}")
                ) { Text("Apply") }
            },
            dismissButton = {
                TextButton(onClick = { customXDialogOpen = false }) { Text("Cancel") }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TechnicalScoreRuleCard(
    rule: TechnicalScoreConditionRule,
    canRemove: Boolean,
    onChangeTimeframe: (ChartTimeframe) -> Unit,
    onToggleRating: (ScoreRating) -> Unit,
    onSelectMinScore: (Int) -> Unit,
    onRemove: () -> Unit
) {
    val marketColors = LocalMarketColors.current
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, marketColors.cardBorder),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("ts_rule_card_${rule.id}")
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TimeframeDropdownChip(
                        selected = rule.timeframe,
                        onSelect = onChangeTimeframe,
                        testTag = "ts_tf_${rule.id}"
                    )
                    Text(
                        text = if (rule.minScore != null) {
                            "Technical Score ≥ ${rule.minScore}"
                        } else {
                            rule.ratings.joinToString(" OR ") { it.label }
                        },
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                if (canRemove) {
                    IconButton(
                        onClick = onRemove,
                        modifier = Modifier
                            .size(28.dp)
                            .testTag("ts_remove_${rule.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Remove condition",
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                technicalScoreOptions.forEach { rating ->
                    val selected = rule.minScore == null && rating in rule.ratings
                    CompactSelectableChip(
                        selected = selected,
                        onClick = { onToggleRating(rating) },
                        label = rating.label,
                        modifier = Modifier.testTag("ts_rating_${rule.id}_${rating.shortCode.lowercase()}")
                    )
                }
                technicalMinScoreThresholds.forEach { threshold ->
                    val selected = rule.minScore == threshold
                    CompactSelectableChip(
                        selected = selected,
                        onClick = { onSelectMinScore(threshold) },
                        label = "≥ $threshold",
                        modifier = Modifier.testTag("ts_min_${rule.id}_$threshold")
                    )
                }
            }
        }
    }
}

@Composable
private fun TimeframeDropdownChip(
    selected: ChartTimeframe,
    onSelect: (ChartTimeframe) -> Unit,
    testTag: String
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = MaterialTheme.colorScheme.secondaryContainer,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
            onClick = { expanded = true },
            modifier = Modifier.testTag(testTag)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(start = 8.dp, end = 4.dp, top = 5.dp, bottom = 5.dp)
            ) {
                Text(
                    text = selected.label,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
                Icon(
                    imageVector = Icons.Rounded.ArrowDropDown,
                    contentDescription = "Select timeframe",
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            conditionTimeframes.forEach { tf ->
                DropdownMenuItem(
                    text = { Text(tf.label) },
                    onClick = {
                        expanded = false
                        onSelect(tf)
                    }
                )
            }
        }
    }
}

@Composable
private fun OperatorConnectorRow(
    operator: ConditionLogic,
    onToggle: () -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        OperatorPill(operator = operator, onClick = onToggle, testTag = testTag)
    }
}

@Composable
private fun OperatorPill(
    operator: ConditionLogic,
    onClick: () -> Unit,
    testTag: String
) {
    val marketColors = LocalMarketColors.current
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = if (operator == ConditionLogic.AND) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            marketColors.signalAmberContainer
        },
        border = BorderStroke(
            1.dp,
            if (operator == ConditionLogic.AND) {
                MaterialTheme.colorScheme.primary
            } else {
                marketColors.signalAmber
            }
        ),
        onClick = onClick,
        modifier = Modifier.testTag(testTag)
    ) {
        Text(
            text = operator.shortLabel,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = if (operator == ConditionLogic.AND) {
                MaterialTheme.colorScheme.onPrimaryContainer
            } else {
                marketColors.signalAmber
            },
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun StaticRuleBadge(
    text: String,
    active: Boolean
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = if (active) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
        }
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = if (active) {
                MaterialTheme.colorScheme.onPrimaryContainer
            } else {
                LocalMarketColors.current.subtleText
            },
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
        )
    }
}

private fun ConditionLogic.toggled(): ConditionLogic =
    if (this == ConditionLogic.AND) ConditionLogic.OR else ConditionLogic.AND

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PriceVsMaRuleCard(
    rule: PriceVsMaConditionRule,
    canRemove: Boolean,
    onToggleEnabled: () -> Unit,
    onChangeTimeframe: (ChartTimeframe) -> Unit,
    onChangeMaType: (MovingAverageType) -> Unit,
    onChangePeriod: (Int) -> Unit,
    onChangeLeftOperand: (PriceMaOperand) -> Unit,
    onChangeRightOperand: (PriceMaOperand) -> Unit,
    onRemove: () -> Unit
) {
    val marketColors = LocalMarketColors.current
    var periodMenuOpen by remember { mutableStateOf(false) }
    var leftMenuOpen by remember { mutableStateOf(false) }
    var rightMenuOpen by remember { mutableStateOf(false) }
    var customPeriodDialogOpen by remember { mutableStateOf(false) }
    var customPeriodInput by remember(rule.period) { mutableStateOf(rule.period.toString()) }

    val leftOptions = listOf(PriceMaOperand.CURRENT_CLOSE, PriceMaOperand.CURRENT_MA)
    val rightOptions = if (rule.leftOperand == PriceMaOperand.CURRENT_CLOSE) {
        listOf(PriceMaOperand.PREVIOUS_CLOSE, PriceMaOperand.PREVIOUS_MA, PriceMaOperand.CURRENT_MA)
    } else {
        listOf(PriceMaOperand.PREVIOUS_CLOSE, PriceMaOperand.PREVIOUS_MA)
    }
    val summaryText = "${rule.timeframe.label}: ${rule.leftOperand.displayLabel(rule.maType, rule.period)} > ${rule.rightOperand.displayLabel(rule.maType, rule.period)}"

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (rule.enabled) {
            MaterialTheme.colorScheme.surface
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
        },
        border = BorderStroke(
            1.dp,
            if (rule.enabled) MaterialTheme.colorScheme.primary.copy(alpha = 0.45f) else marketColors.cardBorder
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("pma_rule_card_${rule.id}")
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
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
                        .minimumInteractiveComponentSize()
                        .clickable(onClick = onToggleEnabled)
                        .testTag("pma_rule_toggle_${rule.id}")
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(18.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .background(
                                if (rule.enabled) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.surfaceVariant
                            )
                    ) {
                        if (rule.enabled) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(13.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = summaryText,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = if (rule.enabled) MaterialTheme.colorScheme.primary else marketColors.subtleText
                    )
                }
                if (canRemove) {
                    IconButton(
                        onClick = onRemove,
                        modifier = Modifier
                            .size(28.dp)
                            .testTag("pma_remove_${rule.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Remove condition",
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }

            // Timeframe, independent EMA/SMA toggle, and configurable N period
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                TimeframeDropdownChip(
                    selected = rule.timeframe,
                    onSelect = onChangeTimeframe,
                    testTag = "pma_tf_${rule.id}"
                )
                MovingAverageType.entries.forEach { type ->
                    CompactSelectableChip(
                        selected = rule.maType == type,
                        onClick = { onChangeMaType(type) },
                        label = type.label,
                        modifier = Modifier.testTag("pma_type_${rule.id}_${type.name.lowercase()}")
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        onClick = { onChangePeriod((rule.period - 1).coerceAtLeast(1)) },
                        enabled = rule.period > 1,
                        modifier = Modifier.testTag("pma_n_minus_${rule.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Remove,
                            contentDescription = "Decrease N period",
                            modifier = Modifier
                                .padding(4.dp)
                                .size(14.dp)
                        )
                    }
                    Box {
                        CompactSelectorPill(
                            text = "N = ${rule.period}",
                            onClick = { periodMenuOpen = true },
                            testTag = "pma_n_value_${rule.id}"
                        )
                        DropdownMenu(
                            expanded = periodMenuOpen,
                            onDismissRequest = { periodMenuOpen = false }
                        ) {
                            priceMaPeriodPresets.forEach { presetN ->
                                DropdownMenuItem(
                                    text = { Text("${rule.maType.label}($presetN)") },
                                    onClick = {
                                        periodMenuOpen = false
                                        onChangePeriod(presetN)
                                    },
                                    modifier = Modifier.testTag("pma_n_${rule.id}_$presetN")
                                )
                            }
                            DropdownMenuItem(
                                text = { Text("Custom N…") },
                                onClick = {
                                    periodMenuOpen = false
                                    customPeriodInput = rule.period.toString()
                                    customPeriodDialogOpen = true
                                },
                                modifier = Modifier.testTag("pma_n_custom_${rule.id}")
                            )
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        onClick = { onChangePeriod((rule.period + 1).coerceAtMost(500)) },
                        modifier = Modifier.testTag("pma_n_plus_${rule.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = "Increase N period",
                            modifier = Modifier
                                .padding(4.dp)
                                .size(14.dp)
                        )
                    }
                }
            }

            // Configurable Left > Right operand comparison
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box {
                    CompactSelectorPill(
                        text = rule.leftOperand.displayLabel(rule.maType, rule.period),
                        onClick = { leftMenuOpen = true },
                        testTag = "pma_left_${rule.id}"
                    )
                    DropdownMenu(
                        expanded = leftMenuOpen,
                        onDismissRequest = { leftMenuOpen = false }
                    ) {
                        leftOptions.forEach { opt ->
                            DropdownMenuItem(
                                text = { Text(opt.displayLabel(rule.maType, rule.period)) },
                                onClick = {
                                    leftMenuOpen = false
                                    onChangeLeftOperand(opt)
                                },
                                modifier = Modifier.testTag("pma_left_${rule.id}_${opt.name.lowercase()}")
                            )
                        }
                    }
                }

                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                    modifier = Modifier.align(Alignment.CenterVertically)
                ) {
                    Text(
                        text = ">",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }

                Box {
                    CompactSelectorPill(
                        text = rule.rightOperand.displayLabel(rule.maType, rule.period),
                        onClick = { rightMenuOpen = true },
                        testTag = "pma_right_${rule.id}"
                    )
                    DropdownMenu(
                        expanded = rightMenuOpen,
                        onDismissRequest = { rightMenuOpen = false }
                    ) {
                        rightOptions.forEach { opt ->
                            DropdownMenuItem(
                                text = { Text(opt.displayLabel(rule.maType, rule.period)) },
                                onClick = {
                                    rightMenuOpen = false
                                    onChangeRightOperand(opt)
                                },
                                modifier = Modifier.testTag("pma_right_${rule.id}_${opt.name.lowercase()}")
                            )
                        }
                    }
                }
            }
        }
    }

    if (customPeriodDialogOpen) {
        AlertDialog(
            onDismissRequest = { customPeriodDialogOpen = false },
            title = { Text("${rule.maType.label} Period (N)") },
            text = {
                OutlinedTextField(
                    value = customPeriodInput,
                    onValueChange = { raw -> customPeriodInput = raw.filter { it.isDigit() }.take(3) },
                    label = { Text("Period N (1, 2, 3...)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.testTag("pma_n_input_${rule.id}")
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val parsed = customPeriodInput.toIntOrNull()?.coerceIn(1, 500) ?: 20
                        customPeriodDialogOpen = false
                        onChangePeriod(parsed)
                    },
                    modifier = Modifier.testTag("pma_n_confirm_${rule.id}")
                ) { Text("Apply") }
            },
            dismissButton = {
                TextButton(onClick = { customPeriodDialogOpen = false }) { Text("Cancel") }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MaCrossRuleCard(
    rule: MaCrossConditionRule,
    canRemove: Boolean,
    onChangeTimeframe: (ChartTimeframe) -> Unit,
    onChangeMaType: (MovingAverageType) -> Unit,
    onToggleInnerJoin: () -> Unit,
    onSelectInnerMatchMode: (ConditionMatchMode) -> Unit,
    onChangeInnerMinCount: (Int) -> Unit,
    onTogglePair: (MovingAverageCrossPair) -> Unit,
    onRemove: () -> Unit
) {
    val marketColors = LocalMarketColors.current
    val innerMode = rule.matchMode ?: if (rule.innerJoin == ConditionLogic.AND) {
        ConditionMatchMode.ALL
    } else {
        ConditionMatchMode.ANY
    }
    val pairCount = rule.pairs.size.coerceAtLeast(1)

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, marketColors.cardBorder),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("mac_rule_card_${rule.id}")
    ) {
        Column(
            modifier = Modifier.padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    TimeframeDropdownChip(
                        selected = rule.timeframe,
                        onSelect = onChangeTimeframe,
                        testTag = "mac_tf_${rule.id}"
                    )
                    MovingAverageType.entries.forEach { type ->
                        CompactSelectableChip(
                            selected = rule.maType == type,
                            onClick = { onChangeMaType(type) },
                            label = type.label,
                            modifier = Modifier.testTag("mac_type_${rule.id}_${type.name.lowercase()}")
                        )
                    }
                    OperatorPill(
                        operator = rule.innerJoin,
                        onClick = onToggleInnerJoin,
                        testTag = "mac_inner_${rule.id}"
                    )
                }
                if (canRemove) {
                    IconButton(
                        onClick = onRemove,
                        modifier = Modifier
                            .size(26.dp)
                            .testTag("mac_remove_${rule.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Remove condition",
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
            }

            if (rule.pairs.isNotEmpty()) {
                MatchModeStepperRow(
                    label = "Match",
                    mode = innerMode,
                    minCount = rule.minMatchCount.coerceIn(1, pairCount),
                    maxCount = pairCount,
                    onSelectMode = onSelectInnerMatchMode,
                    onChangeMinCount = onChangeInnerMinCount,
                    testTagPrefix = "mac_pairs_${rule.id}"
                )
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                MovingAverageCrossPair.entries.forEach { pair ->
                    val selected = pair in rule.pairs
                    CompactSelectableChip(
                        selected = selected,
                        onClick = { onTogglePair(pair) },
                        label = "${rule.maType.label} ${pair.label}",
                        modifier = Modifier.testTag("mac_pair_${rule.id}_${pair.name.lowercase()}")
                    )
                }
            }
        }
    }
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
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("${testTagPrefix}_conditions_bar")
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = when (mode) {
                        ConditionMatchMode.ALL -> "ALL"
                        ConditionMatchMode.ANY -> "ANY 1"
                        ConditionMatchMode.AT_LEAST_N -> "ANY $minCount/$maxCount"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            MatchModeStepperRow(
                label = null,
                mode = mode,
                minCount = minCount,
                maxCount = maxCount,
                onSelectMode = onSelectMode,
                onChangeMinCount = onChangeMinCount,
                testTagPrefix = testTagPrefix
            )
            if (mode != ConditionMatchMode.ALL) {
                Text(
                    text = if (mode == ConditionMatchMode.ANY) {
                        "Shows stocks matching ANY 1 of your enabled conditions."
                    } else {
                        "Shows stocks matching at least $minCount of $maxCount enabled conditions."
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = marketColors.subtleText
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MatchModeStepperRow(
    label: String?,
    mode: ConditionMatchMode,
    minCount: Int,
    maxCount: Int,
    onSelectMode: (ConditionMatchMode) -> Unit,
    onChangeMinCount: (Int) -> Unit,
    testTagPrefix: String
) {
    val marketColors = LocalMarketColors.current
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (label != null) {
                Text(
                    text = "$label:",
                    style = MaterialTheme.typography.labelSmall,
                    color = marketColors.subtleText,
                    modifier = Modifier.align(Alignment.CenterVertically)
                )
            }
            CompactSelectableChip(
                selected = mode == ConditionMatchMode.ALL,
                onClick = { onSelectMode(ConditionMatchMode.ALL) },
                label = "Match ALL",
                modifier = Modifier.testTag("${testTagPrefix}_mode_all")
            )
            CompactSelectableChip(
                selected = mode == ConditionMatchMode.ANY,
                onClick = { onSelectMode(ConditionMatchMode.ANY) },
                label = "Match ANY",
                modifier = Modifier.testTag("${testTagPrefix}_mode_any")
            )
            CompactSelectableChip(
                selected = mode == ConditionMatchMode.AT_LEAST_N,
                onClick = { onSelectMode(ConditionMatchMode.AT_LEAST_N) },
                label = "At least N",
                modifier = Modifier.testTag("${testTagPrefix}_mode_at_least_n")
            )
        }
        if (mode == ConditionMatchMode.AT_LEAST_N) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "Min matches:",
                    style = MaterialTheme.typography.labelSmall,
                    color = marketColors.subtleText
                )
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, marketColors.cardBorder)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                    ) {
                        IconButton(
                            onClick = { onChangeMinCount((minCount - 1).coerceAtLeast(1)) },
                            enabled = minCount > 1,
                            modifier = Modifier
                                .size(26.dp)
                                .testTag("${testTagPrefix}_n_minus")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Remove,
                                contentDescription = "Decrease minimum match count",
                                modifier = Modifier.size(14.dp)
                            )
                        }
                        Text(
                            text = "$minCount of $maxCount",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .padding(horizontal = 4.dp)
                                .testTag("${testTagPrefix}_n_value")
                        )
                        IconButton(
                            onClick = { onChangeMinCount((minCount + 1).coerceAtMost(maxCount.coerceAtLeast(1))) },
                            enabled = minCount < maxCount,
                            modifier = Modifier
                                .size(26.dp)
                                .testTag("${testTagPrefix}_n_plus")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = "Increase minimum match count",
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactSelectableChip(
    selected: Boolean,
    onClick: () -> Unit,
    label: String,
    modifier: Modifier = Modifier
) {
    val marketColors = LocalMarketColors.current
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surface
        },
        border = BorderStroke(
            width = 1.dp,
            color = if (selected) {
                MaterialTheme.colorScheme.primary
            } else {
                marketColors.cardBorder
            }
        ),
        onClick = onClick,
        modifier = modifier
            .height(28.dp)
            .semantics { this.selected = selected }
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 8.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                maxLines = 1
            )
        }
    }
}

private fun effectiveRuleDisplayMode(
    explicitMode: ConditionMatchMode?,
    joinOperators: List<ConditionLogic>
): ConditionMatchMode {
    if (explicitMode != null) return explicitMode
    if (joinOperators.size <= 1) return ConditionMatchMode.ALL
    val tail = joinOperators.drop(1)
    return if (tail.all { it == ConditionLogic.AND }) {
        ConditionMatchMode.ALL
    } else {
        ConditionMatchMode.ANY
    }
}

private val priceIndicatorQuickPresets = listOf(
    "pi_preset_daily_close_gt_hl2" to (
        "D Close > D HL2" to PriceIndicatorConditionRule(
            id = "pi_preset_d_c_hl2",
            left = PriceIndicatorOperand(PriceIndicatorSource.CLOSE, PriceIndicatorTimeframe.D1, 1),
            operator = PriceComparisonOperator.GREATER_THAN,
            right = PriceIndicatorOperand(PriceIndicatorSource.HL2, PriceIndicatorTimeframe.D1, 1)
        )
    ),
    "pi_preset_15m_hl2_gt_ohlc4" to (
        "15m HL2 > 15m OHLC4" to PriceIndicatorConditionRule(
            id = "pi_preset_15m_hl2_ohlc4",
            left = PriceIndicatorOperand(PriceIndicatorSource.HL2, PriceIndicatorTimeframe.M15, 1),
            operator = PriceComparisonOperator.GREATER_THAN,
            right = PriceIndicatorOperand(PriceIndicatorSource.OHLC4, PriceIndicatorTimeframe.M15, 1)
        )
    ),
    "pi_preset_daily_hlc3_gt_weekly_close" to (
        "D HLC3 > W Close" to PriceIndicatorConditionRule(
            id = "pi_preset_d_hlc3_w_c",
            left = PriceIndicatorOperand(PriceIndicatorSource.HLC3, PriceIndicatorTimeframe.D1, 1),
            operator = PriceComparisonOperator.GREATER_THAN,
            right = PriceIndicatorOperand(PriceIndicatorSource.CLOSE, PriceIndicatorTimeframe.W1, 1)
        )
    ),
    "pi_preset_daily_close_gt_20p_hl2" to (
        "D Close > 20p HL2" to PriceIndicatorConditionRule(
            id = "pi_preset_d_c_20p_hl2",
            left = PriceIndicatorOperand(PriceIndicatorSource.CLOSE, PriceIndicatorTimeframe.D1, 1),
            operator = PriceComparisonOperator.GREATER_THAN,
            right = PriceIndicatorOperand(PriceIndicatorSource.HL2, PriceIndicatorTimeframe.D1, 20)
        )
    ),
    "pi_preset_daily_close_gt_prev_close" to (
        "D Close > Prev Close" to PriceIndicatorConditionRule(
            id = "pi_preset_d_c_prev_c",
            left = PriceIndicatorOperand(PriceIndicatorSource.CLOSE, PriceIndicatorTimeframe.D1, 1),
            operator = PriceComparisonOperator.GREATER_THAN,
            right = PriceIndicatorOperand(
                PriceIndicatorSource.CLOSE,
                PriceIndicatorTimeframe.D1,
                1,
                PriceIndicatorLookback.ONE_DAY_AGO
            )
        )
    ),
    "pi_preset_daily_close_gt_prev_hl2" to (
        "D Close > Prev HL2" to PriceIndicatorConditionRule(
            id = "pi_preset_d_c_prev_hl2",
            left = PriceIndicatorOperand(PriceIndicatorSource.CLOSE, PriceIndicatorTimeframe.D1, 1),
            operator = PriceComparisonOperator.GREATER_THAN,
            right = PriceIndicatorOperand(
                PriceIndicatorSource.HL2,
                PriceIndicatorTimeframe.D1,
                1,
                PriceIndicatorLookback.ONE_DAY_AGO
            )
        )
    ),
    "pi_preset_daily_close_gt_prev_hlc3" to (
        "D Close > Prev HLC3" to PriceIndicatorConditionRule(
            id = "pi_preset_d_c_prev_hlc3",
            left = PriceIndicatorOperand(PriceIndicatorSource.CLOSE, PriceIndicatorTimeframe.D1, 1),
            operator = PriceComparisonOperator.GREATER_THAN,
            right = PriceIndicatorOperand(
                PriceIndicatorSource.HLC3,
                PriceIndicatorTimeframe.D1,
                1,
                PriceIndicatorLookback.ONE_DAY_AGO
            )
        )
    ),
    "pi_preset_daily_close_gt_prev_ohlc4" to (
        "D Close > Prev OHLC4" to PriceIndicatorConditionRule(
            id = "pi_preset_d_c_prev_ohlc4",
            left = PriceIndicatorOperand(PriceIndicatorSource.CLOSE, PriceIndicatorTimeframe.D1, 1),
            operator = PriceComparisonOperator.GREATER_THAN,
            right = PriceIndicatorOperand(
                PriceIndicatorSource.OHLC4,
                PriceIndicatorTimeframe.D1,
                1,
                PriceIndicatorLookback.ONE_DAY_AGO
            )
        )
    )
)

private val priceIndicatorPeriodChoices = listOf(1, 5, 10, 14, 20, 50, 100, 200)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PriceIndicatorsCollapsibleSection(
    conditionConfig: ScreenerConditionConfig,
    onUpdateConditionConfig: ((ScreenerConditionConfig) -> ScreenerConditionConfig) -> Unit
) {
    val marketColors = LocalMarketColors.current
    var expanded by remember { mutableStateOf(conditionConfig.priceIndicatorsEnabled) }
    val activeCount = conditionConfig.priceIndicatorRules.count { it.enabled }

    LaunchedEffect(conditionConfig.priceIndicatorsEnabled) {
        if (conditionConfig.priceIndicatorsEnabled) {
            expanded = true
        }
    }

    val subtitle = if (activeCount > 0 && conditionConfig.priceIndicatorsEnabled) {
        val candleLabel = if (conditionConfig.priceIndicatorsIncludeIncomplete) "Live candle" else "Completed"
        "$activeCount condition(s) • $candleLabel"
    } else {
        "HL2, HLC3, OHLC4 & Close across 5m–Monthly"
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (conditionConfig.priceIndicatorsEnabled) {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
        } else {
            MaterialTheme.colorScheme.surface
        },
        border = BorderStroke(
            1.dp,
            if (conditionConfig.priceIndicatorsEnabled) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
            } else {
                marketColors.cardBorder
            }
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("condition_card_price_indicators")
    ) {
            Column(modifier = Modifier.padding(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clickable { expanded = !expanded }
                        .padding(vertical = 2.dp)
                        .testTag("price_indicators_collapse_toggle"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = if (expanded) "Collapse Price Indicators" else "Expand Price Indicators",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Price Indicators",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = marketColors.subtleText
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OperatorPill(
                        operator = conditionConfig.priceIndicatorsJoin,
                        onClick = {
                            expanded = true
                            onUpdateConditionConfig {
                                it.copy(
                                    priceIndicatorsEnabled = true,
                                    priceIndicatorsJoin = it.priceIndicatorsJoin.toggled()
                                )
                            }
                        },
                        testTag = "condition_card_price_indicators_join"
                    )
                    Switch(
                        checked = conditionConfig.priceIndicatorsEnabled,
                        onCheckedChange = { enabled ->
                            if (enabled) expanded = true
                            onUpdateConditionConfig { it.copy(priceIndicatorsEnabled = enabled) }
                        },
                        modifier = Modifier.testTag("condition_card_price_indicators_switch")
                    )
                }
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier.padding(top = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    // Candle completion mode setting (Completed candles by default)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        CompactSelectableChip(
                            selected = !conditionConfig.priceIndicatorsIncludeIncomplete,
                            onClick = {
                                onUpdateConditionConfig {
                                    it.copy(
                                        priceIndicatorsEnabled = true,
                                        priceIndicatorsIncludeIncomplete = false
                                    )
                                }
                            },
                            label = "Completed Candles",
                            modifier = Modifier.testTag("price_indicators_completed_only")
                        )
                        CompactSelectableChip(
                            selected = conditionConfig.priceIndicatorsIncludeIncomplete,
                            onClick = {
                                onUpdateConditionConfig {
                                    it.copy(
                                        priceIndicatorsEnabled = true,
                                        priceIndicatorsIncludeIncomplete = true
                                    )
                                }
                            },
                            label = "Include Live Candle",
                            modifier = Modifier.testTag("price_indicators_include_incomplete")
                        )
                    }

                    // Compact 1-tap quick presets for common multi-TF / multi-period comparisons
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        priceIndicatorQuickPresets.forEach { (tag, labelAndTemplate) ->
                            val (presetLabel, template) = labelAndTemplate
                            val alreadyPresent = conditionConfig.priceIndicatorRules.any {
                                it.enabled &&
                                    it.left == template.left &&
                                    it.operator == template.operator &&
                                    it.right == template.right
                            }
                            CompactSelectableChip(
                                selected = alreadyPresent,
                                onClick = {
                                    onUpdateConditionConfig { cfg ->
                                        val isUntouchedDefault = !cfg.priceIndicatorsEnabled &&
                                            cfg.priceIndicatorRules == defaultPriceIndicatorRules()
                                        val baseList = if (isUntouchedDefault) emptyList() else cfg.priceIndicatorRules
                                        val newRule = template.copy(id = nextPriceIndicatorRuleId(baseList))
                                        val updatedRules = if (alreadyPresent) {
                                            cfg.priceIndicatorRules
                                        } else {
                                            baseList + newRule
                                        }
                                        val maxN = updatedRules.count { it.enabled }.coerceAtLeast(1)
                                        cfg.copy(
                                            priceIndicatorsEnabled = true,
                                            priceIndicatorsMinMatchCount = cfg.priceIndicatorsMinMatchCount.coerceIn(1, maxN),
                                            priceIndicatorRules = updatedRules
                                        )
                                    }
                                },
                                label = presetLabel,
                                modifier = Modifier.testTag(tag)
                            )
                        }
                    }

                    val enabledPiRules = conditionConfig.priceIndicatorRules.filter { it.enabled }
                    val enabledPiRulesCount = enabledPiRules.size
                    if (enabledPiRulesCount >= 2) {
                        MatchModeStepperRow(
                            label = "Match conditions",
                            mode = effectiveRuleDisplayMode(
                                explicitMode = conditionConfig.priceIndicatorsMatchMode,
                                joinOperators = enabledPiRules.map { it.joinOperator }
                            ),
                            minCount = conditionConfig.priceIndicatorsMinMatchCount.coerceIn(1, enabledPiRulesCount),
                            maxCount = enabledPiRulesCount,
                            onSelectMode = { mode ->
                                onUpdateConditionConfig { cfg ->
                                    val maxN = cfg.priceIndicatorRules.count { it.enabled }.coerceAtLeast(1)
                                    val defaultN = if (mode == ConditionMatchMode.AT_LEAST_N) {
                                        cfg.priceIndicatorsMinMatchCount.coerceIn(if (maxN >= 2) 2 else 1, maxN)
                                    } else {
                                        cfg.priceIndicatorsMinMatchCount.coerceIn(1, maxN)
                                    }
                                    val syncedJoin = if (mode == ConditionMatchMode.ALL) ConditionLogic.AND else ConditionLogic.OR
                                    cfg.copy(
                                        priceIndicatorsEnabled = true,
                                        priceIndicatorsMatchMode = mode,
                                        priceIndicatorsMinMatchCount = defaultN,
                                        priceIndicatorRules = cfg.priceIndicatorRules.map { r ->
                                            if (r.enabled) r.copy(joinOperator = syncedJoin) else r
                                        }
                                    )
                                }
                            },
                            onChangeMinCount = { count ->
                                onUpdateConditionConfig { cfg ->
                                    val maxN = cfg.priceIndicatorRules.count { it.enabled }.coerceAtLeast(1)
                                    cfg.copy(
                                        priceIndicatorsEnabled = true,
                                        priceIndicatorsMatchMode = ConditionMatchMode.AT_LEAST_N,
                                        priceIndicatorsMinMatchCount = count.coerceIn(1, maxN)
                                    )
                                }
                            },
                            testTagPrefix = "pi_rules"
                        )
                    }

                    conditionConfig.priceIndicatorRules.forEachIndexed { idx, rule ->
                        if (idx > 0) {
                            OperatorConnectorRow(
                                operator = rule.joinOperator,
                                onToggle = {
                                    onUpdateConditionConfig { cfg ->
                                        cfg.copy(
                                            priceIndicatorsEnabled = true,
                                            priceIndicatorsMatchMode = null,
                                            priceIndicatorRules = cfg.priceIndicatorRules.map { r ->
                                                if (r.id == rule.id) {
                                                    r.copy(joinOperator = r.joinOperator.toggled())
                                                } else {
                                                    r
                                                }
                                            }
                                        )
                                    }
                                },
                                testTag = "pi_rule_join_${rule.id}"
                            )
                        }
                        PriceIndicatorRuleCard(
                            rule = rule,
                            canRemove = conditionConfig.priceIndicatorRules.size > 1,
                            onToggleEnabled = {
                                onUpdateConditionConfig { cfg ->
                                    val nextRules = cfg.priceIndicatorRules.map { r ->
                                        if (r.id == rule.id) r.copy(enabled = !r.enabled) else r
                                    }
                                    val maxN = nextRules.count { it.enabled }.coerceAtLeast(1)
                                    cfg.copy(
                                        priceIndicatorsEnabled = true,
                                        priceIndicatorsMinMatchCount = cfg.priceIndicatorsMinMatchCount.coerceIn(1, maxN),
                                        priceIndicatorRules = nextRules
                                    )
                                }
                            },
                            onUpdateRule = { transform ->
                                onUpdateConditionConfig { cfg ->
                                    cfg.copy(
                                        priceIndicatorsEnabled = true,
                                        priceIndicatorRules = cfg.priceIndicatorRules.map { r ->
                                            if (r.id == rule.id) transform(r) else r
                                        }
                                    )
                                }
                            },
                            onRemove = {
                                onUpdateConditionConfig { cfg ->
                                    val nextRules = cfg.priceIndicatorRules.filterNot { it.id == rule.id }
                                    val maxN = nextRules.count { it.enabled }.coerceAtLeast(1)
                                    cfg.copy(
                                        priceIndicatorsEnabled = true,
                                        priceIndicatorsMinMatchCount = cfg.priceIndicatorsMinMatchCount.coerceIn(1, maxN),
                                        priceIndicatorRules = nextRules
                                    )
                                }
                            }
                        )
                    }

                    TextButton(
                        onClick = {
                            onUpdateConditionConfig { cfg ->
                                val nextId = nextPriceIndicatorRuleId(cfg.priceIndicatorRules)
                                val nextRight = if (cfg.priceIndicatorRules.isNotEmpty()) {
                                    PriceIndicatorOperand(PriceIndicatorSource.OHLC4, PriceIndicatorTimeframe.D1, 1)
                                } else {
                                    PriceIndicatorOperand(PriceIndicatorSource.HL2, PriceIndicatorTimeframe.D1, 1)
                                }
                                cfg.copy(
                                    priceIndicatorsEnabled = true,
                                    priceIndicatorRules = cfg.priceIndicatorRules + PriceIndicatorConditionRule(
                                        id = nextId,
                                        left = PriceIndicatorOperand(PriceIndicatorSource.CLOSE, PriceIndicatorTimeframe.D1, 1),
                                        operator = PriceComparisonOperator.GREATER_THAN,
                                        right = nextRight,
                                        joinOperator = ConditionLogic.AND,
                                        enabled = true
                                    )
                                )
                            }
                        },
                        modifier = Modifier.testTag("add_price_indicator_rule_button")
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Add Price Condition")
                    }
                }
            }
        }
    }
}

private fun nextPriceIndicatorRuleId(
    existing: List<PriceIndicatorConditionRule>,
    prefix: String = "pi"
): String {
    var index = existing.size + 1
    while (existing.any { it.id == "${prefix}_$index" }) {
        index++
    }
    return "${prefix}_$index"
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PriceIndicatorRuleCard(
    rule: PriceIndicatorConditionRule,
    canRemove: Boolean,
    onToggleEnabled: () -> Unit,
    onUpdateRule: ((PriceIndicatorConditionRule) -> PriceIndicatorConditionRule) -> Unit,
    onRemove: () -> Unit
) {
    val marketColors = LocalMarketColors.current
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (rule.enabled) {
            MaterialTheme.colorScheme.surface
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
        },
        border = BorderStroke(
            1.dp,
            if (rule.enabled) MaterialTheme.colorScheme.primary.copy(alpha = 0.4f) else marketColors.cardBorder
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("pi_rule_card_${rule.id}")
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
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
                        .minimumInteractiveComponentSize()
                        .clickable(onClick = onToggleEnabled)
                        .testTag("pi_rule_toggle_${rule.id}")
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(18.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .background(
                                if (rule.enabled) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.surfaceVariant
                            )
                    ) {
                        if (rule.enabled) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(13.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "${rule.left.displayLabel()} ${rule.operator.symbol} ${rule.right.displayLabel()}",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = if (rule.enabled) MaterialTheme.colorScheme.primary else marketColors.subtleText
                    )
                }
                if (canRemove) {
                    IconButton(
                        onClick = onRemove,
                        modifier = Modifier
                            .size(28.dp)
                            .testTag("pi_remove_${rule.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Remove price condition",
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }

            // Left operand (A)
            PriceIndicatorOperandRow(
                prefix = "A",
                operand = rule.left,
                onChange = { nextLeft ->
                    onUpdateRule { it.copy(left = nextLeft, enabled = true) }
                },
                testTagPrefix = "pi_left_${rule.id}"
            )

            // Operator selector
            PriceOperatorDropdownChip(
                selected = rule.operator,
                onSelect = { op ->
                    onUpdateRule { it.copy(operator = op, enabled = true) }
                },
                testTag = "pi_op_${rule.id}"
            )

            // Right operand (B)
            PriceIndicatorOperandRow(
                prefix = "B",
                operand = rule.right,
                onChange = { nextRight ->
                    onUpdateRule { it.copy(right = nextRight, enabled = true) }
                },
                testTagPrefix = "pi_right_${rule.id}"
            )

            // Independent previous-period selector for operand B
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "Period B:",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = marketColors.subtleText,
                    modifier = Modifier
                        .align(Alignment.CenterVertically)
                        .padding(end = 2.dp)
                )
                PriceIndicatorLookback.entries.forEach { lb ->
                    val tagSuffix = when (lb) {
                        PriceIndicatorLookback.CURRENT -> "current"
                        PriceIndicatorLookback.ONE_DAY_AGO -> "1d"
                        PriceIndicatorLookback.ONE_WEEK_AGO -> "1w"
                    }
                    CompactSelectableChip(
                        selected = rule.right.lookback == lb,
                        onClick = {
                            onUpdateRule { r ->
                                r.copy(
                                    right = r.right.copy(lookback = lb),
                                    enabled = true
                                )
                            }
                        },
                        label = lb.label,
                        modifier = Modifier.testTag("pi_lookback_${rule.id}_$tagSuffix")
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PriceIndicatorOperandRow(
    prefix: String,
    operand: PriceIndicatorOperand,
    onChange: (PriceIndicatorOperand) -> Unit,
    testTagPrefix: String
) {
    val marketColors = LocalMarketColors.current
    var tfMenuOpen by remember { mutableStateOf(false) }
    var srcMenuOpen by remember { mutableStateOf(false) }
    var periodMenuOpen by remember { mutableStateOf(false) }
    var customPeriodDialogOpen by remember { mutableStateOf(false) }
    var customPeriodInput by remember(operand.period) { mutableStateOf(operand.period.toString()) }

    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = "$prefix:",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = marketColors.subtleText,
            modifier = Modifier
                .align(Alignment.CenterVertically)
                .padding(end = 2.dp)
        )

        // Timeframe selector
        Box {
            CompactSelectorPill(
                text = operand.timeframe.label,
                onClick = { tfMenuOpen = true },
                testTag = "${testTagPrefix}_tf"
            )
            DropdownMenu(
                expanded = tfMenuOpen,
                onDismissRequest = { tfMenuOpen = false }
            ) {
                PriceIndicatorTimeframe.entries.forEach { tf ->
                    DropdownMenuItem(
                        text = { Text("${tf.label} (${tf.shortLabel})") },
                        onClick = {
                            tfMenuOpen = false
                            onChange(operand.copy(timeframe = tf))
                        },
                        modifier = Modifier.testTag("${testTagPrefix}_tf_${tf.name.lowercase()}")
                    )
                }
            }
        }

        // Indicator selector
        Box {
            CompactSelectorPill(
                text = operand.source.label,
                onClick = { srcMenuOpen = true },
                testTag = "${testTagPrefix}_src"
            )
            DropdownMenu(
                expanded = srcMenuOpen,
                onDismissRequest = { srcMenuOpen = false }
            ) {
                PriceIndicatorSource.entries.forEach { src ->
                    DropdownMenuItem(
                        text = { Text("${src.label}  ${src.formulaLabel}") },
                        onClick = {
                            srcMenuOpen = false
                            onChange(operand.copy(source = src))
                        },
                        modifier = Modifier.testTag("${testTagPrefix}_src_${src.name.lowercase()}")
                    )
                }
            }
        }

        // Period selector (1 = current/bar value; N > 1 = N-period average)
        Box {
            CompactSelectorPill(
                text = if (operand.period == 1) "1p (Bar)" else "${operand.period}p",
                onClick = { periodMenuOpen = true },
                testTag = "${testTagPrefix}_period"
            )
            DropdownMenu(
                expanded = periodMenuOpen,
                onDismissRequest = { periodMenuOpen = false }
            ) {
                priceIndicatorPeriodChoices.forEach { p ->
                    DropdownMenuItem(
                        text = { Text(if (p == 1) "1 period (Bar value)" else "$p-period") },
                        onClick = {
                            periodMenuOpen = false
                            onChange(operand.copy(period = p))
                        },
                        modifier = Modifier.testTag("${testTagPrefix}_period_$p")
                    )
                }
                DropdownMenuItem(
                    text = { Text("Custom period…") },
                    onClick = {
                        periodMenuOpen = false
                        customPeriodInput = operand.period.toString()
                        customPeriodDialogOpen = true
                    },
                    modifier = Modifier.testTag("${testTagPrefix}_period_custom")
                )
            }
        }
    }

    if (customPeriodDialogOpen) {
        AlertDialog(
            onDismissRequest = { customPeriodDialogOpen = false },
            title = { Text("Custom Lookback Period") },
            text = {
                OutlinedTextField(
                    value = customPeriodInput,
                    onValueChange = { raw ->
                        customPeriodInput = raw.filter { it.isDigit() }.take(3)
                    },
                    label = { Text("Periods (1–500)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.testTag("${testTagPrefix}_period_input")
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val parsed = customPeriodInput.toIntOrNull()?.coerceIn(1, 500) ?: 1
                        customPeriodDialogOpen = false
                        onChange(operand.copy(period = parsed))
                    },
                    modifier = Modifier.testTag("${testTagPrefix}_period_confirm")
                ) {
                    Text("Apply")
                }
            },
            dismissButton = {
                TextButton(onClick = { customPeriodDialogOpen = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun PriceOperatorDropdownChip(
    selected: PriceComparisonOperator,
    onSelect: (PriceComparisonOperator) -> Unit,
    testTag: String
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
            onClick = { expanded = true },
            modifier = Modifier.testTag(testTag)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(start = 10.dp, end = 6.dp, top = 5.dp, bottom = 5.dp)
            ) {
                Text(
                    text = "${selected.symbol}  ${selected.label}",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
                Icon(
                    imageVector = Icons.Rounded.ArrowDropDown,
                    contentDescription = "Select comparison operator",
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            PriceComparisonOperator.entries.forEach { op ->
                DropdownMenuItem(
                    text = { Text("${op.symbol}  ${op.label}") },
                    onClick = {
                        expanded = false
                        onSelect(op)
                    },
                    modifier = Modifier.testTag("${testTag}_${op.name.lowercase()}")
                )
            }
        }
    }
}

@Composable
private fun CompactSelectorPill(
    text: String,
    onClick: () -> Unit,
    testTag: String
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
        onClick = onClick,
        modifier = Modifier.testTag(testTag)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 8.dp, end = 4.dp, top = 5.dp, bottom = 5.dp)
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSecondaryContainer
            )
            Icon(
                imageVector = Icons.Rounded.ArrowDropDown,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}



