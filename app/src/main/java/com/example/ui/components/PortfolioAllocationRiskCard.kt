package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.indicator.PortfolioAnalyticsSnapshot
import com.example.domain.indicator.PortfolioBenchmarkOption
import com.example.domain.indicator.PortfolioRiskLevel
import com.example.ui.theme.LocalMarketColors
import com.example.ui.theme.TabularPriceStyle
import com.example.ui.viewmodel.AiPortfolioUiState
import com.example.ui.viewmodel.PortfolioHoldingUi
import com.example.widget.PortfolioWidgetDataStore
import java.util.Locale
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.min

private enum class UnifiedAllocationMode(val label: String) {
    SECTOR("Sector"),
    STOCK("Stock-wise")
}

private data class UnifiedSlice(
    val id: String,
    val label: String,
    val valueInr: Double,
    val weightPct: Double,
    val holdingCount: Int,
    val color: Color,
    val startAngleDeg: Float,
    val sweepAngleDeg: Float,
    val drawSweepDeg: Float
)

private data class UnifiedRiskSnapshot(
    val totalValue: Double,
    val weightedBeta: Double?,
    val betaCoverageCount: Int,
    val totalHoldings: Int,
    val topHoldingSymbol: String,
    val topHoldingPct: Double,
    val top3Pct: Double,
    val weightedDrawdown52WPct: Double?,
    val slices: List<UnifiedSlice>
)

private val UnifiedPalette = listOf(
    Color(0xFF00B386),
    Color(0xFF2962FF),
    Color(0xFFFF9100),
    Color(0xFF8E24AA),
    Color(0xFF00ACC1),
    Color(0xFFE53935),
    Color(0xFF43A047),
    Color(0xFFF4511E),
    Color(0xFF3949AB),
    Color(0xFF64748B)
)

private fun computeUnifiedAllocationAndRisk(
    holdings: List<PortfolioHoldingUi>,
    mode: UnifiedAllocationMode
): UnifiedRiskSnapshot? {
    val positive = holdings.filter { it.currentValue.isFinite() && it.currentValue > 0.0 }
    if (positive.isEmpty()) return null
    val totalValue = positive.sumOf { it.currentValue }
    if (!totalValue.isFinite() || totalValue <= 0.0) return null

    var betaWeightSum = 0.0
    var betaValueSum = 0.0
    var betaCount = 0
    var ddWeightSum = 0.0
    var ddValueSum = 0.0

    for (item in positive) {
        val value = item.currentValue
        val stock = item.stock
        val beta = stock?.technicals?.beta?.takeIf { it.isFinite() && it > 0.0 }
        if (beta != null) {
            betaWeightSum += beta * value
            betaValueSum += value
            betaCount++
        }
        if (stock != null && stock.week52High > 0.0 && stock.downFrom52WHighPercent.isFinite()) {
            ddWeightSum += stock.downFrom52WHighPercent.coerceAtLeast(0.0) * value
            ddValueSum += value
        }
    }

    val sortedHoldings = positive.sortedByDescending { it.currentValue }
    val topHolding = sortedHoldings.firstOrNull()
    val topTicker = topHolding?.let {
        it.stock?.metadata?.ticker?.takeIf { t -> t.isNotBlank() }
            ?: it.holding.symbol.substringBefore('.')
    } ?: "—"
    val topHoldingPct = ((topHolding?.currentValue ?: 0.0) / totalValue) * 100.0
    val top3Pct = (sortedHoldings.take(3).sumOf { it.currentValue } / totalValue) * 100.0

    data class Bucket(val id: String, val label: String, val value: Double, val count: Int)

    val rawBuckets = when (mode) {
        UnifiedAllocationMode.SECTOR -> {
            positive.groupBy { item ->
                val raw = item.stock?.metadata?.sector?.trim().orEmpty()
                if (raw.isNotBlank() && !raw.equals("Unknown", ignoreCase = true)) raw else "Other"
            }.map { (sector, items) ->
                Bucket(
                    id = "sec_$sector",
                    label = sector,
                    value = items.sumOf { it.currentValue },
                    count = items.size
                )
            }
        }
        UnifiedAllocationMode.STOCK -> {
            positive.groupBy { it.holding.symbol }.map { (sym, items) ->
                val first = items.first()
                val label = first.stock?.metadata?.ticker?.takeIf { it.isNotBlank() }
                    ?: sym.substringBefore('.')
                Bucket(
                    id = "stk_$sym",
                    label = label,
                    value = items.sumOf { it.currentValue },
                    count = items.size
                )
            }
        }
    }.sortedByDescending { it.value }

    val maxDirectSlices = 7
    val consolidated = if (rawBuckets.size > maxDirectSlices) {
        val top = rawBuckets.take(maxDirectSlices - 1)
        val tail = rawBuckets.drop(maxDirectSlices - 1)
        top + Bucket(
            id = "others",
            label = "Others (${tail.size})",
            value = tail.sumOf { it.value },
            count = tail.sumOf { it.count }
        )
    } else {
        rawBuckets
    }

    val gapDeg = if (consolidated.size > 1) 2.0f else 0f
    var startAngle = -90f
    val slices = consolidated.mapIndexed { idx, bucket ->
        val weight = (bucket.value / totalValue) * 100.0
        val sweep = ((bucket.value / totalValue) * 360.0).toFloat().coerceAtLeast(1.8f)
        val slice = UnifiedSlice(
            id = bucket.id,
            label = bucket.label,
            valueInr = bucket.value,
            weightPct = weight,
            holdingCount = bucket.count,
            color = UnifiedPalette[idx % UnifiedPalette.size],
            startAngleDeg = startAngle,
            sweepAngleDeg = sweep,
            drawSweepDeg = (sweep - gapDeg).coerceAtLeast(0.9f)
        )
        startAngle += sweep
        slice
    }

    return UnifiedRiskSnapshot(
        totalValue = totalValue,
        weightedBeta = if (betaValueSum > 0.0) betaWeightSum / betaValueSum else null,
        betaCoverageCount = betaCount,
        totalHoldings = positive.size,
        topHoldingSymbol = topTicker,
        topHoldingPct = topHoldingPct,
        top3Pct = top3Pct,
        weightedDrawdown52WPct = if (ddValueSum > 0.0) ddWeightSum / ddValueSum else null,
        slices = slices
    )
}

/**
 * Unified collapsible "Allocation & Risk" card merging Asset Allocation donut and
 * Risk/Beta/Sector Exposure into one zero-duplication card with zero allocations inside `onDraw`.
 */
@Composable
fun PortfolioAllocationRiskCard(
    holdings: List<PortfolioHoldingUi>,
    analytics: PortfolioAnalyticsSnapshot? = null,
    portfolioAiState: AiPortfolioUiState = AiPortfolioUiState.Idle,
    onSelectBenchmark: (PortfolioBenchmarkOption) -> Unit = {},
    onReviewPortfolioAi: () -> Unit = {},
    onAnalyzeSymbol: (String) -> Unit = {},
    onRiskFreeRateChanged: (Double) -> Unit = {},
    modifier: Modifier = Modifier
) {
    if (holdings.isEmpty()) return

    val marketColors = LocalMarketColors.current
    var isExpanded by rememberSaveable("portfolio_allocation_risk_expanded_v2") { mutableStateOf(false) }
    var groupingMode by rememberSaveable("portfolio_allocation_risk_mode") { mutableStateOf(UnifiedAllocationMode.SECTOR) }
    var selectedSliceId by rememberSaveable("portfolio_allocation_risk_selected", groupingMode) {
        mutableStateOf<String?>(null)
    }

    val snapshot = remember(holdings, groupingMode) {
        computeUnifiedAllocationAndRisk(holdings, groupingMode)
    } ?: return

    val selectedSlice = remember(snapshot.slices, selectedSliceId) {
        selectedSliceId?.let { id -> snapshot.slices.firstOrNull { it.id == id } }
    }

    val beta = analytics?.weightedBeta ?: snapshot.weightedBeta
    val betaCoverage = if (analytics != null && analytics.betaCoverageCount > 0) {
        analytics.betaCoverageCount
    } else {
        snapshot.betaCoverageCount
    }
    val (betaLabel, betaColor, betaContainer) = when {
        beta == null -> Triple("N/A", marketColors.subtleText, MaterialTheme.colorScheme.surfaceVariant)
        beta < 0.8 -> Triple("DEFENSIVE", marketColors.gain, marketColors.gainContainer)
        beta <= 1.25 -> Triple("BALANCED", MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f))
        else -> Triple("AGGRESSIVE", marketColors.loss, marketColors.lossContainer)
    }
    val (concLabel, concColor) = when {
        snapshot.topHoldingPct >= 35.0 || snapshot.top3Pct >= 75.0 -> "High" to marketColors.loss
        snapshot.topHoldingPct >= 20.0 || snapshot.top3Pct >= 55.0 -> "Moderate" to marketColors.signalAmber
        else -> "Low" to marketColors.gain
    }
    val riskLevel = analytics?.riskLevel
    val (riskColor, riskBg) = when (riskLevel) {
        PortfolioRiskLevel.HIGH -> marketColors.loss to marketColors.lossContainer
        PortfolioRiskLevel.LOW -> marketColors.gain to marketColors.gainContainer
        else -> marketColors.signalAmber to marketColors.signalAmberContainer
    }
    val driftAlert = analytics?.primaryDriftAlert

    val density = LocalDensity.current
    val baseStroke = remember(density) { Stroke(width = with(density) { 16.dp.toPx() }, cap = StrokeCap.Butt) }
    val activeStroke = remember(density) { Stroke(width = with(density) { 20.dp.toPx() }, cap = StrokeCap.Butt) }
    val betaBarWidthPx = remember(density) { with(density) { 4.dp.toPx() } }
    val outerMarkerRadiusPx = remember(density) { with(density) { 4.5.dp.toPx() } }
    val innerMarkerRadiusPx = remember(density) { with(density) { 3.dp.toPx() } }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, marketColors.cardBorder),
        modifier = modifier
            .fillMaxWidth()
            .testTag("portfolio_allocation_risk_card")
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            // Collapsible header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(role = Role.Button) { isExpanded = !isExpanded }
                    .padding(vertical = 2.dp)
                    .testTag("portfolio_allocation_risk_toggle"),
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
                        text = "Allocation & Risk",
                        style = MaterialTheme.typography.titleSmall.copy(fontSize = 12.5.sp),
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = betaContainer
                    ) {
                        Text(
                            text = betaLabel,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, letterSpacing = 0.35.sp),
                            fontWeight = FontWeight.Bold,
                            color = betaColor,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.5.dp)
                        )
                    }
                    if (riskLevel != null) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = riskBg,
                            modifier = Modifier.testTag("allocation_risk_score_pill")
                        ) {
                            Text(
                                text = "Risk: ${riskLevel.label}",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                fontWeight = FontWeight.Bold,
                                color = riskColor,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.5.dp)
                            )
                        }
                    }
                }
                Icon(
                    imageVector = if (isExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = if (isExpanded) "Collapse allocation and risk" else "Expand allocation and risk",
                    tint = marketColors.subtleText,
                    modifier = Modifier.size(18.dp)
                )
            }

            AnimatedVisibility(
                visible = isExpanded,
                enter = expandVertically(tween(180)) + fadeIn(tween(150)),
                exit = shrinkVertically(tween(160)) + fadeOut(tween(130))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // Top segmented toggle: Sector | Stock-wise
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            UnifiedAllocationMode.entries.forEach { mode ->
                                val active = groupingMode == mode
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = if (active) {
                                        MaterialTheme.colorScheme.primaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                                    },
                                    border = BorderStroke(
                                        width = 0.8.dp,
                                        color = if (active) MaterialTheme.colorScheme.primary.copy(alpha = 0.55f) else marketColors.cardBorder
                                    ),
                                    onClick = {
                                        if (groupingMode != mode) {
                                            groupingMode = mode
                                            selectedSliceId = null
                                        }
                                    },
                                    modifier = Modifier.testTag(
                                        if (mode == UnifiedAllocationMode.SECTOR) "allocation_mode_sector"
                                        else "allocation_mode_stock"
                                    )
                                ) {
                                    Text(
                                        text = mode.label,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = 10.5.sp,
                                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
                                        ),
                                        color = if (active) MaterialTheme.colorScheme.primary else marketColors.subtleText,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }

                        Text(
                            text = if (selectedSlice != null) "Tap again to clear" else "Tap slice",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                            color = marketColors.subtleText
                        )
                    }

                    // Compact main row: Donut chart on left, 3 Risk Metrics stacked on right
                    val compactTotalText = remember(snapshot.totalValue) {
                        PortfolioWidgetDataStore.formatCompactInr(snapshot.totalValue)
                    }
                    val surfaceColor = MaterialTheme.colorScheme.surface
                    val trackBg = MaterialTheme.colorScheme.surfaceVariant
                    val gainC = marketColors.gain
                    val primaryC = MaterialTheme.colorScheme.primary
                    val lossC = marketColors.loss

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.size(120.dp)
                        ) {
                            Canvas(
                                modifier = Modifier
                                    .size(116.dp)
                                    .semantics {
                                        contentDescription = "Interactive portfolio allocation donut chart"
                                    }
                                    .testTag("portfolio_allocation_pie_canvas")
                                    .pointerInput(snapshot.slices) {
                                        detectTapGestures { tapOffset ->
                                            val cx = size.width / 2f
                                            val cy = size.height / 2f
                                            val dx = tapOffset.x - cx
                                            val dy = tapOffset.y - cy
                                            val dist = hypot(dx, dy)
                                            val maxR = min(cx, cy)
                                            if (dist < maxR * 0.42f || dist > maxR) {
                                                selectedSliceId = null
                                                return@detectTapGestures
                                            }
                                            var deg = (atan2(dy.toDouble(), dx.toDouble()) * 180.0 / PI).toFloat()
                                            if (deg < -90f) deg += 360f
                                            val hit = snapshot.slices.firstOrNull { s ->
                                                deg >= s.startAngleDeg && deg <= (s.startAngleDeg + s.sweepAngleDeg)
                                            } ?: snapshot.slices.lastOrNull()
                                            selectedSliceId = if (hit?.id == selectedSliceId) null else hit?.id
                                        }
                                    }
                            ) {
                                val minDim = min(size.width, size.height)
                                val halfStroke = activeStroke.width / 2f + 2f
                                val arcDiameter = (minDim - halfStroke * 2f).coerceAtLeast(1f)
                                val leftTop = (minDim - arcDiameter) / 2f
                                val arcOffset = Offset(leftTop, leftTop)
                                val arcSize = Size(arcDiameter, arcDiameter)

                                for (i in snapshot.slices.indices) {
                                    val slice = snapshot.slices[i]
                                    val isSelected = slice.id == selectedSliceId
                                    val dimmed = selectedSliceId != null && !isSelected
                                    drawArc(
                                        color = if (dimmed) slice.color.copy(alpha = 0.28f) else slice.color,
                                        startAngle = slice.startAngleDeg + 1f,
                                        sweepAngle = slice.drawSweepDeg,
                                        useCenter = false,
                                        topLeft = arcOffset,
                                        size = arcSize,
                                        style = if (isSelected) activeStroke else baseStroke
                                    )
                                }

                                drawCircle(
                                    color = surfaceColor,
                                    radius = (arcDiameter - baseStroke.width) / 2f - 1f,
                                    center = center
                                )
                            }

                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                                modifier = Modifier
                                    .width(72.dp)
                                    .testTag("allocation_center_readout")
                            ) {
                                if (selectedSlice != null) {
                                    Text(
                                        text = selectedSlice.label,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = 9.sp,
                                            fontWeight = FontWeight.Bold
                                        ),
                                        color = selectedSlice.color,
                                        textAlign = TextAlign.Center,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = PortfolioWidgetDataStore.formatCompactInr(selectedSlice.valueInr),
                                        style = TabularPriceStyle.copy(
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.ExtraBold
                                        ),
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1
                                    )
                                    Text(
                                        text = String.format(Locale.US, "%.1f%%", selectedSlice.weightPct),
                                        style = TabularPriceStyle.copy(
                                            fontSize = 9.sp,
                                            fontWeight = FontWeight.SemiBold
                                        ),
                                        color = marketColors.subtleText,
                                        maxLines = 1
                                    )
                                } else {
                                    Text(
                                        text = compactTotalText,
                                        style = TabularPriceStyle.copy(
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.ExtraBold
                                        ),
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1
                                    )
                                    Text(
                                        text = "100%",
                                        style = TabularPriceStyle.copy(
                                            fontSize = 9.sp,
                                            fontWeight = FontWeight.SemiBold
                                        ),
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }

                        // 3 Risk Metrics stacked cleanly beside the donut
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            CompactRiskRow(
                                label = "Weighted β",
                                value = beta?.let { String.format(Locale.US, "%.2f", it) } ?: "N/A",
                                sublabel = if (betaCoverage > 0) {
                                    "$betaCoverage/${snapshot.totalHoldings} stocks"
                                } else {
                                    "Insufficient daily history"
                                },
                                valueColor = betaColor
                            )
                            CompactRiskRow(
                                label = "Concentration",
                                value = String.format(Locale.US, "%.0f%%", snapshot.topHoldingPct),
                                sublabel = "${snapshot.topHoldingSymbol} • $concLabel",
                                valueColor = concColor
                            )
                            CompactRiskRow(
                                label = "52W High Gap",
                                value = snapshot.weightedDrawdown52WPct?.let {
                                    String.format(Locale.US, "−%.1f%%", it)
                                } ?: "—",
                                sublabel = "Top 3: ${String.format(Locale.US, "%.0f%%", snapshot.top3Pct)}",
                                valueColor = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }

                    // Beta scale bar (0.3 Defensive — 1.0 Market — 1.8 High β)
                    if (beta != null) {
                        val clamped = ((beta - 0.3) / 1.5).toFloat().coerceIn(0f, 1f)
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Canvas(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(10.dp)
                            ) {
                                val cy = size.height / 2f
                                val w = size.width
                                val x08 = 0.33333334f * w
                                val x125 = 0.6333333f * w
                                drawLine(trackBg, Offset(0f, cy), Offset(w, cy), strokeWidth = betaBarWidthPx, cap = StrokeCap.Round)
                                drawLine(gainC.copy(alpha = 0.65f), Offset(0f, cy), Offset(x08, cy), strokeWidth = betaBarWidthPx, cap = StrokeCap.Round)
                                drawLine(primaryC.copy(alpha = 0.65f), Offset(x08, cy), Offset(x125, cy), strokeWidth = betaBarWidthPx)
                                drawLine(lossC.copy(alpha = 0.65f), Offset(x125, cy), Offset(w, cy), strokeWidth = betaBarWidthPx, cap = StrokeCap.Round)
                                val markerX = clamped * w
                                drawCircle(Color.White, radius = outerMarkerRadiusPx, center = Offset(markerX, cy))
                                drawCircle(betaColor, radius = innerMarkerRadiusPx, center = Offset(markerX, cy))
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "0.3 Defensive",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp),
                                    color = marketColors.subtleText
                                )
                                Text(
                                    text = "1.0 Market",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp),
                                    color = marketColors.subtleText
                                )
                                Text(
                                    text = "1.8 High β",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp),
                                    color = marketColors.subtleText
                                )
                            }
                        }
                    }

                    // Single unified breakdown list (no duplicate exposure lists)
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        snapshot.slices.forEach { slice ->
                            val isSelected = slice.id == selectedSliceId
                            val dimmed = selectedSliceId != null && !isSelected
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(
                                        if (isSelected) slice.color.copy(alpha = 0.12f)
                                        else Color.Transparent
                                    )
                                    .clickable {
                                        selectedSliceId = if (isSelected) null else slice.id
                                    }
                                    .padding(horizontal = 4.dp, vertical = 3.dp)
                                    .testTag("allocation_row_${slice.id}"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(if (dimmed) slice.color.copy(alpha = 0.35f) else slice.color)
                                )
                                Text(
                                    text = slice.label,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 10.5.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                    ),
                                    color = if (dimmed) marketColors.subtleText else MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1.05f)
                                )
                                Box(
                                    modifier = Modifier
                                        .weight(0.9f)
                                        .height(6.dp)
                                        .clip(RoundedCornerShape(3.dp))
                                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth((slice.weightPct / 100.0).toFloat().coerceIn(0.03f, 1f))
                                            .fillMaxHeight()
                                            .clip(RoundedCornerShape(3.dp))
                                            .background(if (dimmed) slice.color.copy(alpha = 0.35f) else slice.color)
                                    )
                                }
                                Text(
                                    text = "${String.format(Locale.US, "%.1f%%", slice.weightPct)} • ${PortfolioWidgetDataStore.formatCompactInr(slice.valueInr)}",
                                    style = TabularPriceStyle.copy(
                                        fontSize = 9.5.sp,
                                        fontWeight = FontWeight.SemiBold
                                    ),
                                    color = if (dimmed) marketColors.subtleText.copy(alpha = 0.6f) else marketColors.subtleText,
                                    maxLines = 1,
                                    softWrap = false,
                                    textAlign = TextAlign.End
                                )
                            }
                        }
                    }

                    // Rebalancing Drift Alert Pill (>5% sector deviation vs benchmark)
                    if (driftAlert != null) {
                        Surface(
                            shape = RoundedCornerShape(7.dp),
                            color = marketColors.signalAmberContainer,
                            border = BorderStroke(0.6.dp, marketColors.signalAmber.copy(alpha = 0.45f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("allocation_drift_alert_pill")
                        ) {
                            Text(
                                text = String.format(
                                    Locale.US,
                                    "Rebalancing Drift: %s %.1f%% vs Nifty %.1f%% (%+.1f%%)",
                                    driftAlert.sector,
                                    driftAlert.portfolioWeightPct,
                                    driftAlert.benchmarkWeightPct,
                                    driftAlert.driftPct
                                ),
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp, fontWeight = FontWeight.SemiBold),
                                color = marketColors.signalAmber,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }

                    if (analytics != null) {
                        analytics.advancedRisk?.let { advRisk ->
                            PortfolioAdvancedRiskSection(
                                risk = advRisk,
                                onRiskFreeRateChanged = onRiskFreeRateChanged,
                                onAnalyzeSymbol = onAnalyzeSymbol
                            )
                        }

                        ValuationDivergenceTableCard(
                            rows = analytics.valuationRows,
                            onRowClick = onAnalyzeSymbol
                        )

                        RelativePerformanceTableCard(
                            rows = analytics.relativePerformanceRows,
                            portfolioSummary = analytics.relativePortfolioSummary,
                            selectedBenchmark = analytics.selectedBenchmark,
                            onRowClick = onAnalyzeSymbol
                        )

                        PortfolioQuickAiSection(
                            analytics = analytics,
                            aiState = portfolioAiState,
                            onReviewPortfolioAi = onReviewPortfolioAi
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactRiskRow(
    label: String,
    value: String,
    sublabel: String,
    valueColor: Color
) {
    val marketColors = LocalMarketColors.current
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                    color = marketColors.subtleText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = sublabel,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp),
                    color = marketColors.subtleText.copy(alpha = 0.85f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = value,
                style = TabularPriceStyle.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Bold),
                color = valueColor,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}
