package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.model.HoldingSortField
import com.example.domain.model.HoldingSortState
import com.example.ui.theme.LocalMarketColors

@Composable
fun StockSortBar(
    sortState: HoldingSortState,
    onSelectField: (HoldingSortField) -> Unit,
    tagPrefix: String,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    fields: List<HoldingSortField> = HoldingSortField.entries
) {
    val marketColors = LocalMarketColors.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .testTag("${tagPrefix}_sort_bar"),
        horizontalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.SwapVert,
                contentDescription = "Sort options",
                tint = marketColors.subtleText,
                modifier = Modifier.size(if (compact) 11.dp else 13.dp)
            )
            Text(
                text = "Sort:",
                style = MaterialTheme.typography.labelSmall.copy(fontSize = if (compact) 9.5.sp else 10.5.sp),
                color = marketColors.subtleText,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                softWrap = false
            )
        }

        fields.forEach { field ->
            val isSelected = sortState.field == field
            val fieldTag = when (field) {
                HoldingSortField.DEFAULT -> "${tagPrefix}_sort_default"
                HoldingSortField.PERCENT_GAIN -> "${tagPrefix}_sort_percent_gain"
                HoldingSortField.DAY_CHANGE -> "${tagPrefix}_sort_day_change"
                HoldingSortField.VG_SCORE -> "${tagPrefix}_sort_vg_score"
                HoldingSortField.COMBINED_SCORE -> "${tagPrefix}_sort_combined_score"
                HoldingSortField.PRICE -> "${tagPrefix}_sort_price"
                HoldingSortField.SYMBOL -> "${tagPrefix}_sort_symbol"
            }

            Surface(
                shape = RoundedCornerShape(999.dp),
                color = if (isSelected) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surface
                },
                border = BorderStroke(
                    width = 1.dp,
                    color = if (isSelected) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        marketColors.cardBorder
                    }
                ),
                onClick = { onSelectField(field) },
                modifier = Modifier.testTag(fieldTag)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(if (compact) 2.dp else 3.dp),
                    modifier = Modifier.padding(
                        horizontal = if (compact) 7.dp else 9.dp,
                        vertical = if (compact) 2.dp else 4.dp
                    )
                ) {
                    Text(
                        text = field.label,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = if (compact) 10.sp else 11.sp),
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        maxLines = 1,
                        softWrap = false
                    )
                    if (isSelected && field != HoldingSortField.DEFAULT) {
                        Icon(
                            imageVector = if (sortState.descending) {
                                Icons.Rounded.ArrowDownward
                            } else {
                                Icons.Rounded.ArrowUpward
                            },
                            contentDescription = if (sortState.descending) {
                                "Sorted descending"
                            } else {
                                "Sorted ascending"
                            },
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(if (compact) 10.dp else 11.dp)
                        )
                    }
                }
            }
        }
    }
}
