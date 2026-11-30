package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DonutLarge
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.LocalMarketColors
import com.example.ui.theme.TabularPriceStyle
import com.example.ui.viewmodel.PortfolioHoldingUi
import com.example.ui.viewmodel.PortfolioUiState
import java.util.Locale
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

private enum class AllocationGroupingMode(val label: String) {
    SECTOR("Sector"),
    STOCK("Stock-wise")
}

private data class AllocationSlice(
    val id: String,
    val label: String,
    val valueInr: Double,
    val weightPercent: Double,
    val holdingCount: Int,
    val color: Color,
    val startAngleDeg: Float,
    val sweepAngleDeg: Float
)

private val AllocationPalette = listOf(
    Color(0xFF00B386), // Emerald
    Color(0xFF2962FF), // Royal Blue
    Color(0xFFFF9100), // Amber
    Color(0xFF8E24AA), // Violet
    Color(0xFF00ACC1), // Cyan
    Color(0xFFE53935), // Crimson
    Color(0xFF43A047), // Forest Green
    Color(0xFFF4511E), // Deep Orange
    Color(0xFF3949AB), // Indigo
    Color(0xFFD81B60), // Magenta
    Color(0xFF00897B), // Teal
    Color(0xFF6D4C41)  // Warm Bronze
)

private fun buildAllocationSlices(
    holdings: List<PortfolioHoldingUi>,
    mode: AllocationGroupingMode
): List<AllocationSlice> {
    if (holdings.isEmpty()) return emptyList()

    data class RawBucket(val key: String, val label: String, val value: Double, val count: Int)

    val rawBuckets = when (mode) {
        AllocationGroupingMode.SECTOR -> {
            holdings
                .filter { it.currentValue.isFinite() && it.currentValue > 0.0 }
                .groupBy { item ->
                    item.stock?.metadata?.sector?.trim()?.takeIf { it.isNotEmpty() } ?: "Unclassified"
                }
                .map { (sector, items) ->
                    RawBucket(
                        key = "sec_$sector",
                        label = sector,
                        value = items.sumOf { it.currentValue },
                        count = items.size
                    )
                }
        }
        AllocationGroupingMode.STOCK -> {
            holdings
                .filter { it.currentValue.isFinite() && it.currentValue > 0.0 }
                .groupBy { it.holding.symbol }
                .map { (sym, items) ->
                    val first = items.first()
                    val label = first.stock?.metadata?.ticker?.takeIf { it.isNotBlank() }
                        ?: sym.substringBefore('.')
                    RawBucket(
                        key = "stk_$sym",
                        label = label,
                        value = items.sumOf { it.currentValue },
                        count = items.size
                    )
                }
        }
    }.sortedByDescending { it.value }

    if (rawBuckets.isEmpty()) return emptyList()

    val maxDirectSlices = 9
    val consolidated = if (rawBuckets.size > maxDirectSlices) {
        val top = rawBuckets.take(maxDirectSlices - 1)
        val tail = rawBuckets.drop(maxDirectSlices - 1)
        top + RawBucket(
            key = "others",
            label = "Others (${tail.size})",
            value = tail.sumOf { it.value },
            count = tail.sumOf { it.count }
        )
    } else {
        rawBuckets
    }

    val total = consolidated.sumOf { it.value }
    if (!total.isFinite() || total <= 0.0) return emptyList()

    var currentStart = -90f
    return consolidated.mapIndexed { idx, bucket ->
        val weight = (bucket.value / total) * 100.0
        val sweep = ((bucket.value / total) * 360.0).toFloat().coerceAtLeast(1.2f)
        val slice = AllocationSlice(
            id = bucket.key,
            label = bucket.label,
            valueInr = bucket.value,
            weightPercent = weight,
            holdingCount = bucket.count,
            color = AllocationPalette[idx % AllocationPalette.size],
            startAngleDeg = currentStart,
            sweepAngleDeg = sweep
        )
        currentStart += sweep
        slice
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PortfolioAssetAllocationCard(
    uiState: PortfolioUiState,
    modifier: Modifier = Modifier
) {
    if (uiState.holdings.isEmpty()) return

    val marketColors = LocalMarketColors.current
    var isExpanded by rememberSaveable { mutableStateOf(false) }
    var groupingMode by rememberSaveable { mutableStateOf(AllocationGroupingMode.SECTOR) }
    var selectedSliceId by rememberSaveable(groupingMode) { mutableStateOf<String?>(null) }

    val slices = remember(uiState.holdings, groupingMode) {
        buildAllocationSlices(uiState.holdings, groupingMode)
    }
    if (slices.isEmpty()) return

    val totalValue = remember(slices) { slices.sumOf { it.valueInr } }
    val selectedSlice = remember(slices, selectedSliceId) {
        selectedSliceId?.let { id -> slices.firstOrNull { it.id == id } }
    }
    val topSlice = slices.first()

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, marketColors.cardBorder),
        modifier = modifier
            .fillMaxWidth()
            .testTag("portfolio_asset_allocation_card")
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            // Compact collapsible header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(role = Role.Button) { isExpanded = !isExpanded }
                    .padding(vertical = 2.dp)
                    .testTag("portfolio_asset_allocation_toggle"),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DonutLarge,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "Asset Allocation",
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
                    ) {
                        Text(
                            text = "${topSlice.label} ${String.format(Locale.US, "%.1f%%", topSlice.weightPercent)}",
                            style = TabularPriceStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
                            color = marketColors.subtleText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
                Icon(
                    imageVector = if (isExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = if (isExpanded) "Collapse asset allocation" else "Expand asset allocation",
                    tint = marketColors.subtleText,
                    modifier = Modifier.size(18.dp)
                )
            }

            AnimatedVisibility(
                visible = isExpanded,
                enter = expandVertically(tween(200)) + fadeIn(tween(180)),
                exit = shrinkVertically(tween(180)) + fadeOut(tween(150))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // Grouping mode pills (Sector vs Stock-wise)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            AllocationGroupingMode.entries.forEach { mode ->
                                val active = groupingMode == mode
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = if (active) {
                                        MaterialTheme.colorScheme.primaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                                    },
                                    border = BorderStroke(
                                        width = 1.dp,
                                        color = if (active) MaterialTheme.colorScheme.primary.copy(alpha = 0.6f) else marketColors.cardBorder
                                    ),
                                    onClick = {
                                        if (groupingMode != mode) {
                                            groupingMode = mode
                                            selectedSliceId = null
                                        }
                                    },
                                    modifier = Modifier.testTag(
                                        if (mode == AllocationGroupingMode.SECTOR) "allocation_mode_sector"
                                        else "allocation_mode_stock"
                                    )
                                ) {
                                    Text(
                                        text = mode.label,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = 11.sp,
                                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
                                        ),
                                        color = if (active) MaterialTheme.colorScheme.primary else marketColors.subtleText,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }

                        Text(
                            text = "Tap slice for details",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = marketColors.subtleText
                        )
                    }

                    // Interactive Donut Pie Chart + Center Readout
                    val activePulse by animateFloatAsState(
                        targetValue = if (selectedSlice != null) 1f else 0f,
                        animationSpec = tween(220),
                        label = "allocation_slice_highlight"
                    )
                    val surfaceColor = MaterialTheme.colorScheme.surface

                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(190.dp)
                    ) {
                        Canvas(
                            modifier = Modifier
                                .size(182.dp)
                                .semantics {
                                    contentDescription = "Interactive portfolio asset allocation pie chart"
                                }
                                .testTag("portfolio_allocation_pie_canvas")
                                .pointerInput(slices) {
                                    detectTapGestures { tapOffset ->
                                        val cx = size.width / 2f
                                        val cy = size.height / 2f
                                        val dx = tapOffset.x - cx
                                        val dy = tapOffset.y - cy
                                        val dist = hypot(dx, dy)
                                        val maxR = min(cx, cy)
                                        if (dist < maxR * 0.34f || dist > maxR) {
                                            // Tapping center hole clears selection
                                            selectedSliceId = null
                                            return@detectTapGestures
                                        }
                                        // Convert atan2 (-180..180, 0 at 3 o'clock) into sweep angle starting from -90 deg (12 o'clock)
                                        var deg = (atan2(dy.toDouble(), dx.toDouble()) * 180.0 / PI).toFloat()
                                        if (deg < -90f) deg += 360f
                                        val hit = slices.firstOrNull { s ->
                                            val start = s.startAngleDeg
                                            val end = s.startAngleDeg + s.sweepAngleDeg
                                            deg >= start && deg <= end
                                        } ?: slices.lastOrNull()
                                        selectedSliceId = if (hit?.id == selectedSliceId) null else hit?.id
                                    }
                                }
                        ) {
                            val minDim = min(size.width, size.height)
                            val strokePx = minDim * 0.19f
                            val baseRadius = (minDim - strokePx) / 2f - 10f
                            val center = Offset(size.width / 2f, size.height / 2f)
                            val gapDeg = if (slices.size > 1) 1.5f else 0f

                            slices.forEach { slice ->
                                val isSelected = slice.id == selectedSliceId
                                val dimmed = selectedSliceId != null && !isSelected
                                val extraStroke = if (isSelected) 7f * activePulse else 0f
                                val radialShift = if (isSelected) 6f * activePulse else 0f
                                val midRad = ((slice.startAngleDeg + slice.sweepAngleDeg / 2f) * PI / 180.0)
                                val offsetCenter = Offset(
                                    x = center.x + (cos(midRad) * radialShift).toFloat(),
                                    y = center.y + (sin(midRad) * radialShift).toFloat()
                                )
                                val arcRadius = baseRadius
                                val topLeft = Offset(
                                    x = offsetCenter.x - arcRadius,
                                    y = offsetCenter.y - arcRadius
                                )
                                val arcSize = Size(arcRadius * 2f, arcRadius * 2f)
                                val sweep = (slice.sweepAngleDeg - gapDeg).coerceAtLeast(0.8f)

                                drawArc(
                                    color = if (dimmed) slice.color.copy(alpha = 0.32f) else slice.color,
                                    startAngle = slice.startAngleDeg + gapDeg / 2f,
                                    sweepAngle = sweep,
                                    useCenter = false,
                                    topLeft = topLeft,
                                    size = arcSize,
                                    style = Stroke(width = strokePx + extraStroke, cap = StrokeCap.Butt)
                                )
                            }

                            // Crisp inner donut cutout ring
                            drawCircle(
                                color = surfaceColor,
                                radius = baseRadius - strokePx / 2f - 1f,
                                center = center
                            )
                        }

                        // Center readout
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                            modifier = Modifier
                                .width(108.dp)
                                .testTag("allocation_center_readout")
                        ) {
                            if (selectedSlice != null) {
                                Text(
                                    text = selectedSlice.label,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.Bold
                                    ),
                                    color = selectedSlice.color,
                                    textAlign = TextAlign.Center,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = Formatters.formatInr(selectedSlice.valueInr),
                                    style = TabularPriceStyle.copy(
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.ExtraBold
                                    ),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = String.format(Locale.US, "%.1f%%", selectedSlice.weightPercent),
                                    style = TabularPriceStyle.copy(
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.Bold
                                    ),
                                    color = marketColors.subtleText,
                                    maxLines = 1
                                )
                            } else {
                                Text(
                                    text = if (groupingMode == AllocationGroupingMode.SECTOR) {
                                        "${slices.size} Sectors"
                                    } else {
                                        "${uiState.holdings.size} Stocks"
                                    },
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.SemiBold
                                    ),
                                    color = marketColors.subtleText,
                                    maxLines = 1
                                )
                                Text(
                                    text = Formatters.formatInr(totalValue),
                                    style = TabularPriceStyle.copy(
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.ExtraBold
                                    ),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "100%",
                                    style = TabularPriceStyle.copy(
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.SemiBold
                                    ),
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }

                    // Selected slice detail banner when tapped
                    if (selectedSlice != null) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = selectedSlice.color.copy(alpha = 0.12f),
                            border = BorderStroke(1.dp, selectedSlice.color.copy(alpha = 0.45f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("allocation_selected_banner")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(9.dp)
                                            .clip(CircleShape)
                                            .background(selectedSlice.color)
                                    )
                                    Text(
                                        text = if (groupingMode == AllocationGroupingMode.SECTOR) {
                                            "${selectedSlice.label} (${selectedSlice.holdingCount})"
                                        } else {
                                            selectedSlice.label
                                        },
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Text(
                                    text = "${Formatters.formatInr(selectedSlice.valueInr)} • ${String.format(Locale.US, "%.2f%%", selectedSlice.weightPercent)}",
                                    style = TabularPriceStyle.copy(fontSize = 11.5.sp, fontWeight = FontWeight.Bold),
                                    color = selectedSlice.color
                                )
                            }
                        }
                    }

                    // Interactive legend chips
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        slices.forEach { slice ->
                            val isSelected = slice.id == selectedSliceId
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (isSelected) {
                                    slice.color.copy(alpha = 0.16f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                                },
                                border = BorderStroke(
                                    width = if (isSelected) 1.25.dp else 0.75.dp,
                                    color = if (isSelected) slice.color else marketColors.cardBorder
                                ),
                                onClick = {
                                    selectedSliceId = if (isSelected) null else slice.id
                                },
                                modifier = Modifier.testTag("allocation_legend_${slice.id}")
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(7.dp)
                                            .clip(CircleShape)
                                            .background(slice.color)
                                    )
                                    Text(
                                        text = slice.label,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = 10.sp,
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                        ),
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = String.format(Locale.US, "%.1f%%", slice.weightPercent),
                                        style = TabularPriceStyle.copy(
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold
                                        ),
                                        color = marketColors.subtleText
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
