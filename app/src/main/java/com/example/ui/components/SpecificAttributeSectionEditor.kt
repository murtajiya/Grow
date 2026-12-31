package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.clickable
import com.example.domain.indicator.StockAttributeEngine
import com.example.domain.model.ConditionMatchMode
import com.example.domain.model.ScreenerConditionConfig
import com.example.ui.theme.LocalMarketColors
import java.util.Locale

internal fun buildSpecificAttributeSubtitle(cfg: ScreenerConditionConfig): String {
    val active = cfg.ssaAttributeTags.map { it.trim() }.filter { it.isNotEmpty() }
    if (active.isEmpty()) return "Select SSA tags (Leadership, Growth, Margin↑, OSS ≥ 70…)"
    val modeLabel = when (cfg.ssaMatchMode) {
        ConditionMatchMode.ALL -> "All ${active.size}"
        ConditionMatchMode.ANY -> "Any 1/${active.size}"
        ConditionMatchMode.AT_LEAST_N -> "Any ${cfg.ssaMinMatchCount.coerceIn(1, active.size)}/${active.size}"
    }
    val preview = active.take(2).joinToString(", ") + if (active.size > 2) " +${active.size - 2}" else ""
    return "$modeLabel • $preview"
}

/**
 * Editor for `11. Specific Attribute (SSA)` inside the Screener Condition Builder.
 * Replaces the former quick chip-matching filter row under `Cards | Table | Charts | Heatmap`
 * so SSA rules auto-save in Room/local store and sync seamlessly via Firestore.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SpecificAttributeSectionEditor(
    cfg: ScreenerConditionConfig,
    onUpdate: ((ScreenerConditionConfig) -> ScreenerConditionConfig) -> Unit
) {
    val marketColors = LocalMarketColors.current
    var showModeMenu by remember { mutableStateOf(false) }
    val selectedLower = remember(cfg.ssaAttributeTags) {
        cfg.ssaAttributeTags.mapTo(HashSet()) { it.trim().lowercase(Locale.US) }
    }
    val maxAnyCount = cfg.ssaAttributeTags.size.coerceAtLeast(1)
    val effectiveMinMatch = when (cfg.ssaMatchMode) {
        ConditionMatchMode.ANY -> 1
        ConditionMatchMode.AT_LEAST_N -> cfg.ssaMinMatchCount.coerceIn(1, maxAnyCount)
        ConditionMatchMode.ALL -> maxAnyCount
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Match Mode",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold
                ),
                color = marketColors.subtleText
            )
            Box {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f),
                    border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { showModeMenu = true }
                        .testTag("ssa_condition_match_mode_dropdown")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = if (cfg.ssaMatchMode == ConditionMatchMode.ALL) "All" else "Any $effectiveMinMatch",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = MaterialTheme.colorScheme.primary
                        )
                        Icon(
                            imageVector = Icons.Rounded.ArrowDropDown,
                            contentDescription = "Select SSA match mode",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
                DropdownMenu(
                    expanded = showModeMenu,
                    onDismissRequest = { showModeMenu = false }
                ) {
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = "All (match every tag)",
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontWeight = if (cfg.ssaMatchMode == ConditionMatchMode.ALL) FontWeight.Bold else FontWeight.Normal
                                )
                            )
                        },
                        trailingIcon = if (cfg.ssaMatchMode == ConditionMatchMode.ALL) {
                            { Icon(Icons.Rounded.Check, contentDescription = "Selected", modifier = Modifier.size(15.dp)) }
                        } else null,
                        onClick = {
                            onUpdate { it.copy(ssaMatchMode = ConditionMatchMode.ALL) }
                            showModeMenu = false
                        }
                    )
                    for (n in 1..maxAnyCount) {
                        val isSelected = cfg.ssaMatchMode != ConditionMatchMode.ALL && effectiveMinMatch == n
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = "Any $n",
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                    )
                                )
                            },
                            trailingIcon = if (isSelected) {
                                { Icon(Icons.Rounded.Check, contentDescription = "Selected", modifier = Modifier.size(15.dp)) }
                            } else null,
                            onClick = {
                                onUpdate {
                                    it.copy(
                                        ssaMatchMode = if (n == 1) ConditionMatchMode.ANY else ConditionMatchMode.AT_LEAST_N,
                                        ssaMinMatchCount = n
                                    )
                                }
                                showModeMenu = false
                            }
                        )
                    }
                }
            }
        }

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            StockAttributeEngine.ALL_ATTRIBUTE_TAGS.forEach { tag ->
                val isSelected = tag.lowercase(Locale.US) in selectedLower
                FilterChip(
                    selected = isSelected,
                    onClick = {
                        onUpdate { current ->
                            val existing = current.ssaAttributeTags
                            val updated = if (existing.any { it.equals(tag, ignoreCase = true) }) {
                                existing.filterNot { it.equals(tag, ignoreCase = true) }
                            } else {
                                existing + tag
                            }
                            val clampedMin = current.ssaMinMatchCount.coerceIn(1, updated.size.coerceAtLeast(1))
                            current.copy(
                                ssaEnabled = true,
                                ssaAttributeTags = updated,
                                ssaMinMatchCount = clampedMin
                            )
                        }
                    },
                    label = {
                        Text(
                            text = tag,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.5.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                            )
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        selectedLabelColor = MaterialTheme.colorScheme.primary
                    ),
                    border = FilterChipDefaults.filterChipBorder(
                        enabled = true,
                        selected = isSelected,
                        borderColor = marketColors.cardBorder,
                        selectedBorderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)
                    )
                )
            }
        }
    }
}
