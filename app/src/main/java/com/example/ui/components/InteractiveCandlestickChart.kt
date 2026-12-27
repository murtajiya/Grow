package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloseFullscreen
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.model.ChartCandleInterval
import com.example.domain.model.ChartDrawing
import com.example.domain.model.ChartDrawingPoint
import com.example.domain.model.ChartDrawingTool
import com.example.domain.model.ChartPeriodTimeframe
import com.example.domain.model.ChartStyle
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.OhlcCandle
import com.example.domain.model.PivotLevels
import com.example.domain.indicator.SupportResistanceOverlay
import com.example.ui.theme.LocalMarketColors
import com.example.ui.theme.TabularPriceStyle
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.roundToLong

@Composable
fun InteractiveCandlestickChart(
    candles: List<OhlcCandle>,
    vwapSeries: List<Double>,
    ema20Series: List<Double>,
    previousClose: Double,
    chartStyle: ChartStyle,
    showVwap: Boolean,
    showEma20: Boolean,
    showVolume: Boolean,
    modifier: Modifier = Modifier,
    sma20Series: List<Double> = emptyList(),
    sma50Series: List<Double> = emptyList(),
    ema10Series: List<Double> = emptyList(),
    ema50Series: List<Double> = emptyList(),
    ema200Series: List<Double> = emptyList(),
    rsi14Series: List<Double> = emptyList(),
    macdLineSeries: List<Double> = emptyList(),
    macdSignalSeries: List<Double> = emptyList(),
    macdHistogramSeries: List<Double> = emptyList(),
    showSma20: Boolean = false,
    showSma50: Boolean = false,
    showEma10: Boolean = true,
    showEma50: Boolean = false,
    showEma200: Boolean = false,
    showRsi: Boolean = true,
    showMacd: Boolean = false,
    pivotLevels: PivotLevels? = null,
    showPivots: Boolean = false,
    showPriceAxis: Boolean = true,
    onTogglePriceAxis: (() -> Unit)? = null,
    supportResistance: SupportResistanceOverlay? = null,
    showSupportResistance: Boolean = true,
    technicalStatusLabel: String? = null,
    technicalStatusScore: Int? = null,
    technicalStatusTone: Int = 0,
    timeframe: ChartTimeframe = ChartTimeframe.M5,
    periodTimeframe: ChartPeriodTimeframe? = null,
    selectedInterval: ChartCandleInterval? = null,
    onSelectInterval: ((ChartCandleInterval) -> Unit)? = null,
    drawingTool: ChartDrawingTool = ChartDrawingTool.NONE,
    drawings: List<ChartDrawing> = emptyList(),
    pendingTrendlineStart: ChartDrawingPoint? = null,
    onDrawingTap: (candleIndex: Int, price: Double) -> Unit = { _, _ -> },
    fillAvailableHeight: Boolean = false,
    isFullScreen: Boolean = false,
    onToggleFullScreen: (() -> Unit)? = null
) {
    val marketColors = LocalMarketColors.current
    val haptic = LocalHapticFeedback.current
    val coroutineScope = rememberCoroutineScope()
    val textMeasurer = rememberTextMeasurer()

    var selectedIndex by remember(candles) { mutableStateOf<Int?>(null) }

    // Pinch-to-zoom & horizontal pan viewport state
    val totalCount = candles.size
    val minVisibleCandles = minOf(12, totalCount).coerceAtLeast(1)
    val maxVisibleCandles = totalCount.coerceAtLeast(1)
    val defaultVisibleCandles = minOf(maxVisibleCandles, 48).coerceAtLeast(minVisibleCandles)
    var visibleCountFloat by remember(candles) { mutableFloatStateOf(defaultVisibleCandles.toFloat()) }
    var endIndexFloat by remember(candles) { mutableFloatStateOf((totalCount - 1).coerceAtLeast(0).toFloat()) }

    val visibleCount = visibleCountFloat.roundToInt().coerceIn(minVisibleCandles, maxVisibleCandles)
    val visibleEndIdx = if (totalCount > 0) {
        endIndexFloat.roundToInt().coerceIn(visibleCount - 1, totalCount - 1)
    } else {
        0
    }
    val visibleStartIdx = if (totalCount > 0) {
        (visibleEndIdx - visibleCount + 1).coerceIn(0, visibleEndIdx)
    } else {
        0
    }
    val isZoomedIn = totalCount > minVisibleCandles && visibleCount < defaultVisibleCandles

    val gridColor = marketColors.cardBorder.copy(alpha = 0.42f)
    val crosshairColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f)
    val crosshairBadgeBg = MaterialTheme.colorScheme.onSurface
    val crosshairBadgeText = MaterialTheme.colorScheme.surface
    val gainColor = marketColors.gain
    val lossColor = marketColors.loss
    val vwapColor = marketColors.vwapCyan
    val sma20Color = Color(0xFF22C55E)
    val sma50Color = Color(0xFFEC4899)
    val ema10Color = Color(0xFF38BDF8)
    val ema20Color = marketColors.signalAmber
    val ema50Color = Color(0xFFA855F7)
    val ema200Color = Color(0xFFF97316)
    val rsiLineColor = Color(0xFF38BDF8)
    val macdLineColor = Color(0xFF38BDF8)
    val macdSignalColor = Color(0xFFF97316)
    val drawingTrendColor = Color(0xFFFBBF24)
    val drawingHLineColor = Color(0xFF818CF8)
    val primaryColor = MaterialTheme.colorScheme.primary
    val axisLabelColor = marketColors.subtleText
    val surfaceColor = MaterialTheme.colorScheme.surface
    val onSurfaceColor = MaterialTheme.colorScheme.onSurface

    val activeIdx = selectedIndex?.takeIf { it in candles.indices }
        ?: visibleEndIdx.takeIf { it in candles.indices }
        ?: candles.lastIndex
    val activeCandle = candles.getOrNull(activeIdx)
    val activeVwap = vwapSeries.getOrNull(activeIdx)
    val activeSma20 = sma20Series.getOrNull(activeIdx)
    val activeSma50 = sma50Series.getOrNull(activeIdx)
    val activeEma10 = ema10Series.getOrNull(activeIdx)
    val activeEma20 = ema20Series.getOrNull(activeIdx)
    val activeEma50 = ema50Series.getOrNull(activeIdx)
    val activeEma200 = ema200Series.getOrNull(activeIdx)
    val activeRsi = rsi14Series.getOrNull(activeIdx)
    val activeMacd = macdLineSeries.getOrNull(activeIdx)

    val hasRsiPane = showRsi && rsi14Series.size == candles.size && candles.isNotEmpty()
    val hasMacdPane = showMacd && macdLineSeries.size == candles.size && candles.isNotEmpty()
    val chartHeight = when {
        hasRsiPane && hasMacdPane -> 530.dp
        hasRsiPane || hasMacdPane -> 480.dp
        else -> 456.dp
    }
    val srDashEffect = remember { PathEffect.dashPathEffect(floatArrayOf(10f, 7f), 0f) }

    val visibleCandles = remember(candles, visibleStartIdx, visibleEndIdx) {
        if (candles.isEmpty()) emptyList() else candles.subList(visibleStartIdx, visibleEndIdx + 1)
    }
    val visibleVwap = remember(vwapSeries, visibleStartIdx, visibleEndIdx, candles.size) {
        if (vwapSeries.size == candles.size && candles.isNotEmpty()) vwapSeries.subList(visibleStartIdx, visibleEndIdx + 1) else emptyList()
    }
    val visibleSma20 = remember(sma20Series, visibleStartIdx, visibleEndIdx, candles.size) {
        if (sma20Series.size == candles.size && candles.isNotEmpty()) sma20Series.subList(visibleStartIdx, visibleEndIdx + 1) else emptyList()
    }
    val visibleSma50 = remember(sma50Series, visibleStartIdx, visibleEndIdx, candles.size) {
        if (sma50Series.size == candles.size && candles.isNotEmpty()) sma50Series.subList(visibleStartIdx, visibleEndIdx + 1) else emptyList()
    }
    val visibleEma10 = remember(ema10Series, visibleStartIdx, visibleEndIdx, candles.size) {
        if (ema10Series.size == candles.size && candles.isNotEmpty()) ema10Series.subList(visibleStartIdx, visibleEndIdx + 1) else emptyList()
    }
    val visibleEma20 = remember(ema20Series, visibleStartIdx, visibleEndIdx, candles.size) {
        if (ema20Series.size == candles.size && candles.isNotEmpty()) ema20Series.subList(visibleStartIdx, visibleEndIdx + 1) else emptyList()
    }
    val visibleEma50 = remember(ema50Series, visibleStartIdx, visibleEndIdx, candles.size) {
        if (ema50Series.size == candles.size && candles.isNotEmpty()) ema50Series.subList(visibleStartIdx, visibleEndIdx + 1) else emptyList()
    }
    val visibleEma200 = remember(ema200Series, visibleStartIdx, visibleEndIdx, candles.size) {
        if (ema200Series.size == candles.size && candles.isNotEmpty()) ema200Series.subList(visibleStartIdx, visibleEndIdx + 1) else emptyList()
    }
    val visibleRsi = remember(rsi14Series, visibleStartIdx, visibleEndIdx, candles.size) {
        if (rsi14Series.size == candles.size && candles.isNotEmpty()) rsi14Series.subList(visibleStartIdx, visibleEndIdx + 1) else emptyList()
    }
    val visibleMacdLine = remember(macdLineSeries, visibleStartIdx, visibleEndIdx, candles.size) {
        if (macdLineSeries.size == candles.size && candles.isNotEmpty()) macdLineSeries.subList(visibleStartIdx, visibleEndIdx + 1) else emptyList()
    }
    val visibleMacdSignal = remember(macdSignalSeries, visibleStartIdx, visibleEndIdx, candles.size) {
        if (macdSignalSeries.size == candles.size && candles.isNotEmpty()) macdSignalSeries.subList(visibleStartIdx, visibleEndIdx + 1) else emptyList()
    }
    val visibleMacdHist = remember(macdHistogramSeries, visibleStartIdx, visibleEndIdx, candles.size) {
        if (macdHistogramSeries.size == candles.size && candles.isNotEmpty()) macdHistogramSeries.subList(visibleStartIdx, visibleEndIdx + 1) else emptyList()
    }

    val priceBounds = remember(
        visibleCandles, previousClose, showVwap, showSma20, showSma50, showEma10, showEma20, showEma50,
        showEma200, showPivots, showSupportResistance, visibleVwap, visibleSma20, visibleSma50,
        visibleEma10, visibleEma20, visibleEma50, visibleEma200, pivotLevels, supportResistance
    ) {
        computeChartPriceBounds(
            candles = visibleCandles,
            previousClose = previousClose,
            showVwap = showVwap,
            showSma20 = showSma20,
            showSma50 = showSma50,
            showEma10 = showEma10,
            showEma20 = showEma20,
            showEma50 = showEma50,
            showEma200 = showEma200,
            showPivots = showPivots,
            vwapSeries = visibleVwap,
            sma20Series = visibleSma20,
            sma50Series = visibleSma50,
            ema10Series = visibleEma10,
            ema20Series = visibleEma20,
            ema50Series = visibleEma50,
            ema200Series = visibleEma200,
            pivotLevels = pivotLevels,
            supportResistance = supportResistance,
            showSupportResistance = showSupportResistance
        )
    }

    // Updated state references for smooth gesture handling without restarting pointerInput on every frame
    val currentVisibleStart by rememberUpdatedState(visibleStartIdx)
    val currentVisibleCount by rememberUpdatedState(visibleCount)
    val currentPriceBounds by rememberUpdatedState(priceBounds)
    val currentDrawingTool by rememberUpdatedState(drawingTool)
    val currentOnDrawingTap by rememberUpdatedState(onDrawingTap)

    val chartContainerModifier = if (fillAvailableHeight) {
        modifier
            .fillMaxSize()
            .testTag("interactive_chart")
    } else {
        modifier
            .fillMaxWidth()
            .height(chartHeight)
            .testTag("interactive_chart")
    }

    Box(modifier = chartContainerModifier) {
        if (candles.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = "Candles unavailable for this timeframe",
                    style = MaterialTheme.typography.bodySmall,
                    color = marketColors.subtleText
                )
            }
        } else {
            val hasFloatingIntervalBar = onSelectInterval != null
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(candles, showVolume, hasRsiPane, hasMacdPane, hasFloatingIntervalBar, showPriceAxis) {
                        val rightAxisPx = if (showPriceAxis) 46.dp.toPx() else 0f
                        val xAxisPx = 20.dp.toPx()
                        val topLegendPadPx = if (hasFloatingIntervalBar) 44.dp.toPx() else 24.dp.toPx()
                        val paneGapPx = 6.dp.toPx()
                        val touchSlop = viewConfiguration.touchSlop

                        fun xToGlobalCandleIndex(x: Float, width: Int): Int {
                            val plotW = (width - rightAxisPx).coerceAtLeast(1f)
                            val vStart = currentVisibleStart
                            val vCount = currentVisibleCount.coerceAtLeast(1)
                            val clampedX = x.coerceIn(0f, plotW)
                            val localIdx = ((clampedX / plotW) * (vCount - 1).coerceAtLeast(1))
                                .roundToInt()
                                .coerceIn(0, vCount - 1)
                            return (vStart + localIdx).coerceIn(0, candles.lastIndex)
                        }

                        fun yToPrice(y: Float, height: Int): Double {
                            val usableH = (height - xAxisPx).coerceAtLeast(1f)
                            val subCount = (if (hasRsiPane) 1 else 0) + (if (hasMacdPane) 1 else 0)
                            val subFraction = when (subCount) {
                                2 -> 0.36f
                                1 -> 0.21f
                                else -> 0f
                            }
                            val upperH = usableH * (1f - subFraction) - (if (subCount > 0) paneGapPx else 0f)
                            val pricePaneH = if (showVolume) upperH * 0.80f else upperH * 0.96f
                            val plotTop = topLegendPadPx
                            val plotBottom = (pricePaneH - 6f).coerceAtLeast(plotTop + 1f)
                            val innerH = (plotBottom - plotTop).coerceAtLeast(1f)
                            val clampedY = y.coerceIn(plotTop, plotBottom)
                            val norm = 1f - ((clampedY - plotTop) / innerH)
                            val (minPrice, maxPrice) = currentPriceBounds
                            val span = (maxPrice - minPrice).coerceAtLeast(0.01)
                            return minPrice + span * norm.toDouble()
                        }

                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val downPos = down.position
                            var isPinching = false
                            var isHorizontalPanning = false
                            var isCrosshairDragging = false
                            var movedBeyondSlop = false
                            var lastSingleX = downPos.x

                            var longPressJob: Job? = if (currentDrawingTool == ChartDrawingTool.NONE) {
                                coroutineScope.launch {
                                    delay(260L)
                                    if (!isPinching && !isHorizontalPanning && !movedBeyondSlop) {
                                        isCrosshairDragging = true
                                        selectedIndex = xToGlobalCandleIndex(downPos.x, size.width)
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    }
                                }
                            } else {
                                null
                            }

                            try {
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val pressed = event.changes.filter { it.pressed }
                                    if (pressed.isEmpty()) {
                                        longPressJob?.cancel()
                                        if (!isPinching && !isHorizontalPanning && !isCrosshairDragging && !movedBeyondSlop) {
                                            val idx = xToGlobalCandleIndex(downPos.x, size.width)
                                            if (currentDrawingTool != ChartDrawingTool.NONE) {
                                                currentOnDrawingTap(idx, yToPrice(downPos.y, size.height))
                                            } else {
                                                selectedIndex = if (selectedIndex == idx) null else idx
                                            }
                                        }
                                        break
                                    }

                                    if (pressed.size >= 2) {
                                        // Pinch-to-zoom horizontally (+ optional simultaneous pan)
                                        longPressJob?.cancel()
                                        isPinching = true
                                        isCrosshairDragging = false
                                        val plotW = (size.width - rightAxisPx).coerceAtLeast(1f)
                                        val zoom = event.calculateZoom()
                                        val panX = event.calculatePan().x
                                        val centroidX = event.calculateCentroid(useCurrent = true).x.coerceIn(0f, plotW)
                                        val anchorFrac = (centroidX / plotW).coerceIn(0f, 1f)

                                        val oldVis = visibleCountFloat
                                        val oldStart = endIndexFloat - oldVis + 1f
                                        val anchorCandle = oldStart + anchorFrac * (oldVis - 1f)

                                        var newVis = oldVis
                                        if (zoom.isFinite() && zoom > 0.01f && abs(zoom - 1f) > 0.002f) {
                                            newVis = (oldVis / zoom).coerceIn(
                                                minVisibleCandles.toFloat(),
                                                maxVisibleCandles.toFloat()
                                            )
                                        }
                                        val newStartUnclamped = anchorCandle - anchorFrac * (newVis - 1f)
                                        val panCandles = (panX / plotW) * newVis
                                        var newEnd = newStartUnclamped + newVis - 1f - panCandles
                                        val minEnd = (newVis - 1f).coerceAtLeast(0f)
                                        val maxEnd = (candles.size - 1).coerceAtLeast(0).toFloat()
                                        newEnd = newEnd.coerceIn(minEnd, maxEnd)

                                        visibleCountFloat = newVis
                                        endIndexFloat = newEnd
                                        event.changes.forEach { it.consume() }
                                    } else if (!isPinching) {
                                        val change = pressed[0]
                                        val curPos = change.position
                                        val totalDx = curPos.x - downPos.x
                                        val totalDy = curPos.y - downPos.y

                                        if (isCrosshairDragging) {
                                            selectedIndex = xToGlobalCandleIndex(curPos.x, size.width)
                                            change.consume()
                                        } else if (isHorizontalPanning) {
                                            val deltaX = curPos.x - lastSingleX
                                            lastSingleX = curPos.x
                                            val plotW = (size.width - rightAxisPx).coerceAtLeast(1f)
                                            if (visibleCountFloat < maxVisibleCandles.toFloat() - 0.5f) {
                                                // Pan across candles when zoomed in
                                                val candleDelta = (deltaX / plotW) * visibleCountFloat
                                                val minEnd = (visibleCountFloat - 1f).coerceAtLeast(0f)
                                                val maxEnd = (candles.size - 1).coerceAtLeast(0).toFloat()
                                                endIndexFloat = (endIndexFloat - candleDelta).coerceIn(minEnd, maxEnd)
                                            } else {
                                                // At full zoom-out, horizontal scrub drives crosshair cleanly
                                                selectedIndex = xToGlobalCandleIndex(curPos.x, size.width)
                                            }
                                            change.consume()
                                        } else if (abs(totalDx) > touchSlop || abs(totalDy) > touchSlop) {
                                            movedBeyondSlop = true
                                            longPressJob?.cancel()
                                            if (abs(totalDx) > abs(totalDy) * 1.15f) {
                                                if (selectedIndex != null && visibleCountFloat >= maxVisibleCandles.toFloat() - 0.5f) {
                                                    isCrosshairDragging = true
                                                    selectedIndex = xToGlobalCandleIndex(curPos.x, size.width)
                                                } else {
                                                    isHorizontalPanning = true
                                                    lastSingleX = curPos.x
                                                    if (visibleCountFloat >= maxVisibleCandles.toFloat() - 0.5f) {
                                                        selectedIndex = xToGlobalCandleIndex(curPos.x, size.width)
                                                    }
                                                }
                                                change.consume()
                                            }
                                            // If vertical movement dominates, leave unconsumed so parent verticalScroll scrolls freely
                                        }
                                    }
                                }
                            } finally {
                                longPressJob?.cancel()
                            }
                        }
                    }
            ) {
                val rightAxisWidth = if (showPriceAxis) 46.dp.toPx() else 0f
                val xAxisHeight = 16.dp.toPx()
                val topLegendPad = if (hasFloatingIntervalBar) 38.dp.toPx() else 22.dp.toPx()
                val paneGap = 5.dp.toPx()
                val plotWidth = (size.width - rightAxisWidth).coerceAtLeast(1f)
                val usableHeight = (size.height - xAxisHeight).coerceAtLeast(1f)

                val subCount = (if (hasRsiPane) 1 else 0) + (if (hasMacdPane) 1 else 0)
                val subFraction = when (subCount) {
                    2 -> 0.34f
                    1 -> 0.19f
                    else -> 0f
                }
                val upperHeight = usableHeight * (1f - subFraction) - (if (subCount > 0) paneGap else 0f)
                val subTotalHeight = if (subCount > 0) (usableHeight - upperHeight - paneGap) else 0f

                val rsiHeight = when {
                    hasRsiPane && hasMacdPane -> subTotalHeight * 0.48f
                    hasRsiPane -> subTotalHeight
                    else -> 0f
                }
                val macdHeight = when {
                    hasRsiPane && hasMacdPane -> subTotalHeight * 0.48f
                    hasMacdPane -> subTotalHeight
                    else -> 0f
                }
                val rsiTop = upperHeight + paneGap
                val macdTop = if (hasRsiPane) (rsiTop + rsiHeight + paneGap * 0.6f) else (upperHeight + paneGap)

                val pricePaneHeight = if (showVolume) upperHeight * 0.84f else upperHeight * 0.97f
                val volumeTop = upperHeight * 0.86f
                val volumeHeight = upperHeight * 0.13f

                val plotTop = topLegendPad
                val plotBottom = (pricePaneHeight - 4f).coerceAtLeast(plotTop + 1f)
                val plotInnerHeight = (plotBottom - plotTop).coerceAtLeast(1f)

                val (minPrice, maxPrice) = priceBounds
                val priceSpan = (maxPrice - minPrice).coerceAtLeast(0.01)

                fun yPrice(p: Double): Float {
                    val norm = ((p - minPrice) / priceSpan).toFloat()
                    return plotTop + plotInnerHeight * (1f - norm)
                }

                val axisTextStyle = TextStyle(
                    fontSize = 8.sp,
                    color = axisLabelColor,
                    fontFeatureSettings = "tnum"
                )

                // Right Y-Axis Divider (hidden when axis collapsed for full-width chart)
                if (showPriceAxis) {
                    drawLine(
                        color = gridColor,
                        start = Offset(plotWidth, 0f),
                        end = Offset(plotWidth, usableHeight),
                        strokeWidth = 0.75.dp.toPx()
                    )
                }

                // Subtle Horizontal Grid Lines + Optional Right Y-Axis Price Ticks
                val gridSteps = 4
                for (step in 0..gridSteps) {
                    val fraction = step / gridSteps.toFloat()
                    val gy = plotTop + plotInnerHeight * fraction
                    val tickPrice = maxPrice - priceSpan * fraction
                    drawLine(
                        color = gridColor.copy(alpha = 0.50f),
                        start = Offset(0f, gy),
                        end = Offset(plotWidth, gy),
                        strokeWidth = 0.8f
                    )
                    if (showPriceAxis) {
                        val tickLabel = Formatters.formatNumber(
                            tickPrice,
                            decimals = when {
                                tickPrice >= 1000.0 -> 0
                                tickPrice >= 100.0 -> 1
                                else -> 2
                            }
                        )
                        val measured = textMeasurer.measure(tickLabel, axisTextStyle)
                        drawText(
                            textLayoutResult = measured,
                            topLeft = Offset(
                                x = plotWidth + 2.5.dp.toPx(),
                                y = (gy - measured.size.height / 2f).coerceIn(2f, (pricePaneHeight - measured.size.height).coerceAtLeast(2f))
                            )
                        )
                    }
                }

                // Previous Close Dashed Line
                val effectivePrevClose = previousClose.takeIf { it > 0.0 } ?: candles.first().open
                val prevY = yPrice(effectivePrevClose)
                if (prevY in plotTop..plotBottom) {
                    drawLine(
                        color = axisLabelColor.copy(alpha = 0.42f),
                        start = Offset(0f, prevY),
                        end = Offset(plotWidth, prevY),
                        strokeWidth = 1.25f,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(7f, 7f), 0f)
                    )
                }

                val slotWidth = plotWidth / visibleCandles.size.coerceAtLeast(1)
                val candleBodyWidth = (slotWidth * 0.64f).coerceIn(2.0f, 18f)

                // Volume Histogram Bars
                if (showVolume) {
                    val maxVol = visibleCandles.maxOfOrNull { it.volume }?.coerceAtLeast(1L) ?: 1L
                    visibleCandles.forEachIndexed { idx, c ->
                        val cx = idx * slotWidth + slotWidth / 2f
                        val barH = ((c.volume.toFloat() / maxVol.toFloat()) * volumeHeight).coerceAtLeast(2f)
                        val isBull = c.close >= c.open
                        drawRect(
                            color = (if (isBull) gainColor else lossColor).copy(alpha = 0.38f),
                            topLeft = Offset(cx - candleBodyWidth / 2f, volumeTop + (volumeHeight - barH)),
                            size = Size(candleBodyWidth, barH)
                        )
                    }
                }

                // Shared Strong Support & Resistance Overlay (dashed red R1/R2 above LTP, dashed green S1/S2 below LTP)
                // Right-aligned tags with vertical overlap avoidance; removes crowded left-axis R3/R2/P/S2/S3 labels.
                val effectiveSrEntries = when {
                    showSupportResistance && supportResistance != null && !supportResistance.isEmpty -> {
                        (supportResistance.resistances + supportResistance.supports).map { lv ->
                            Triple(lv.label, lv.price, lv.isResistance)
                        }
                    }
                    showPivots && pivotLevels != null && supportResistance == null -> {
                        buildList {
                            if (pivotLevels.r2.isFinite() && pivotLevels.r2 > 0.0) add(Triple("R2", pivotLevels.r2, true))
                            if (pivotLevels.r1.isFinite() && pivotLevels.r1 > 0.0) add(Triple("R1", pivotLevels.r1, true))
                            if (pivotLevels.s1.isFinite() && pivotLevels.s1 > 0.0) add(Triple("S1", pivotLevels.s1, false))
                            if (pivotLevels.s2.isFinite() && pivotLevels.s2 > 0.0) add(Triple("S2", pivotLevels.s2, false))
                        }
                    }
                    else -> emptyList()
                }
                val orderedSrEntries = if (effectiveSrEntries.isNotEmpty()) {
                    effectiveSrEntries
                        .filter { it.second.isFinite() && it.second in minPrice..maxPrice }
                        .sortedBy { yPrice(it.second) }
                } else {
                    emptyList()
                }
                if (orderedSrEntries.isNotEmpty()) {
                    for ((_, levelPrice, isResistance) in orderedSrEntries) {
                        val py = yPrice(levelPrice)
                        if (py !in (plotTop - 4f)..(plotBottom + 4f)) continue
                        val baseColor = if (isResistance) lossColor else gainColor
                        drawLine(
                            color = baseColor.copy(alpha = 0.78f),
                            start = Offset(0f, py),
                            end = Offset(plotWidth, py),
                            strokeWidth = 1.4f,
                            pathEffect = srDashEffect
                        )
                    }
                }

                // Price Action: Candles or Area
                if (chartStyle == ChartStyle.CANDLE) {
                    visibleCandles.forEachIndexed { idx, c ->
                        val cx = idx * slotWidth + slotWidth / 2f
                        val isBull = c.close >= c.open
                        val color = if (isBull) gainColor else lossColor

                        val yHigh = yPrice(c.high)
                        val yLow = yPrice(c.low)
                        val yOpen = yPrice(c.open)
                        val yClose = yPrice(c.close)

                        drawLine(
                            color = color,
                            start = Offset(cx, yHigh),
                            end = Offset(cx, yLow),
                            strokeWidth = 1.6f
                        )

                        val top = min(yOpen, yClose)
                        val bodyH = abs(yOpen - yClose).coerceAtLeast(2.0f)
                        drawRect(
                            color = color,
                            topLeft = Offset(cx - candleBodyWidth / 2f, top),
                            size = Size(candleBodyWidth, bodyH)
                        )
                    }
                } else {
                    val lastClose = visibleCandles.last().close
                    val areaColor = if (lastClose >= effectivePrevClose) gainColor else lossColor
                    val linePath = Path()
                    val fillPath = Path()
                    visibleCandles.forEachIndexed { idx, c ->
                        val cx = idx * slotWidth + slotWidth / 2f
                        val cy = yPrice(c.close)
                        if (idx == 0) {
                            linePath.moveTo(cx, cy)
                            fillPath.moveTo(cx, plotBottom)
                            fillPath.lineTo(cx, cy)
                        } else {
                            linePath.lineTo(cx, cy)
                            fillPath.lineTo(cx, cy)
                        }
                    }
                    val lastX = (visibleCandles.size - 1) * slotWidth + slotWidth / 2f
                    fillPath.lineTo(lastX, plotBottom)
                    fillPath.close()

                    drawPath(
                        path = fillPath,
                        brush = Brush.verticalGradient(
                            colors = listOf(areaColor.copy(alpha = 0.28f), Color.Transparent),
                            startY = plotTop,
                            endY = plotBottom
                        )
                    )
                    drawPath(
                        path = linePath,
                        color = areaColor,
                        style = Stroke(width = 2.8f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )
                }

                // Helper to draw MA/VWAP overlay lines cleanly
                fun drawSeriesOverlay(series: List<Double>, color: Color, width: Float) {
                    if (series.size != visibleCandles.size || series.isEmpty()) return
                    val path = Path()
                    series.forEachIndexed { idx, value ->
                        val cx = idx * slotWidth + slotWidth / 2f
                        val cy = yPrice(value)
                        if (idx == 0) path.moveTo(cx, cy) else path.lineTo(cx, cy)
                    }
                    drawPath(
                        path = path,
                        color = color,
                        style = Stroke(width = width, cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )
                }

                if (showEma200) drawSeriesOverlay(visibleEma200, ema200Color, 1.3.dp.toPx())
                if (showSma50) drawSeriesOverlay(visibleSma50, sma50Color, 1.2.dp.toPx())
                if (showSma20) drawSeriesOverlay(visibleSma20, sma20Color, 1.2.dp.toPx())
                if (showEma50) drawSeriesOverlay(visibleEma50, ema50Color, 1.2.dp.toPx())
                if (showEma20) drawSeriesOverlay(visibleEma20, ema20Color, 1.4.dp.toPx())
                if (showEma10) drawSeriesOverlay(visibleEma10, ema10Color, 1.3.dp.toPx())
                if (showVwap) drawSeriesOverlay(visibleVwap, vwapColor, 1.4.dp.toPx())

                // Overlay compact semi-transparent AMOLED dark S/R pill labels AFTER candles/EMAs so
                // text stays crisp and rightmost active price action remains unobstructed.
                if (orderedSrEntries.isNotEmpty()) {
                    val placedRects = ArrayList<Pair<Float, Float>>(orderedSrEntries.size)
                    val offsetYPx = 2.dp.toPx()
                    val leftPadPx = 4.dp.toPx()
                    val pillBgDark = Color(0xD40A0D12)
                    for ((tag, levelPrice, isResistance) in orderedSrEntries) {
                        val py = yPrice(levelPrice)
                        if (py !in (plotTop - 4f)..(plotBottom + 4f)) continue
                        val baseColor = if (isResistance) lossColor else gainColor
                        val priceText = if (levelPrice >= 1000.0) {
                            "₹${levelPrice.roundToLong()}"
                        } else {
                            String.format(Locale.US, "₹%.1f", levelPrice)
                        }
                        val labelText = "$tag $priceText"
                        val tm = textMeasurer.measure(
                            labelText,
                            TextStyle(
                                fontSize = 8.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = baseColor,
                                fontFeatureSettings = "tnum"
                            )
                        )
                        val badgeH = tm.size.height + 3.dp.toPx()
                        val badgeW = tm.size.width + 8.dp.toPx()
                        var badgeY = if (isResistance) {
                            py - badgeH - offsetYPx
                        } else {
                            py + offsetYPx
                        }
                        if (badgeY < plotTop) badgeY = py + offsetYPx
                        if (badgeY + badgeH > plotBottom) badgeY = py - badgeH - offsetYPx
                        for ((prevTop, prevBot) in placedRects) {
                            if (badgeY < prevBot + 2f && badgeY + badgeH > prevTop - 2f) {
                                badgeY = if (prevBot + 2f + badgeH <= plotBottom) {
                                    prevBot + 2f
                                } else {
                                    (prevTop - badgeH - 2f).coerceAtLeast(plotTop)
                                }
                            }
                        }
                        badgeY = badgeY.coerceIn(plotTop, (plotBottom - badgeH).coerceAtLeast(plotTop))
                        placedRects.add(badgeY to (badgeY + badgeH))

                        val badgeX = leftPadPx
                        drawRoundRect(
                            color = pillBgDark,
                            topLeft = Offset(badgeX, badgeY),
                            size = Size(badgeW, badgeH),
                            cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                        )
                        drawRoundRect(
                            color = baseColor.copy(alpha = 0.52f),
                            topLeft = Offset(badgeX, badgeY),
                            size = Size(badgeW, badgeH),
                            cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
                            style = Stroke(width = 0.75.dp.toPx())
                        )
                        drawText(
                            textLayoutResult = tm,
                            topLeft = Offset(badgeX + 4.dp.toPx(), badgeY + 1.5.dp.toPx())
                        )
                    }
                }

                // User Drawings: Horizontal Support/Resistance Lines & Trendlines (mapped to visible window)
                drawings.forEach { drawing ->
                    when (drawing) {
                        is ChartDrawing.HorizontalLine -> {
                            val hy = yPrice(drawing.price).coerceIn(plotTop, plotBottom)
                            drawLine(
                                color = drawingHLineColor,
                                start = Offset(0f, hy),
                                end = Offset(plotWidth, hy),
                                strokeWidth = 2.0f,
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 6f), 0f)
                            )
                            val tagLabel = Formatters.formatNumber(
                                drawing.price,
                                decimals = if (drawing.price >= 1000.0) 1 else 2
                            )
                            val tm = textMeasurer.measure(
                                tagLabel,
                                TextStyle(fontSize = 8.sp, fontWeight = FontWeight.Bold, color = Color.White, fontFeatureSettings = "tnum")
                            )
                            if (showPriceAxis) {
                                val boxH = tm.size.height + 4f
                                val boxY = (hy - boxH / 2f).coerceIn(plotTop, (plotBottom - boxH).coerceAtLeast(plotTop))
                                drawRoundRect(
                                    color = drawingHLineColor,
                                    topLeft = Offset(plotWidth + 1.5.dp.toPx(), boxY),
                                    size = Size((rightAxisWidth - 2.dp.toPx()).coerceAtLeast(22f), boxH),
                                    cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
                                )
                                drawText(tm, topLeft = Offset(plotWidth + 2.5.dp.toPx(), boxY + 2f))
                            }
                        }
                        is ChartDrawing.TrendLine -> {
                            val sLocal = drawing.start.candleIndex - visibleStartIdx
                            val eLocal = drawing.end.candleIndex - visibleStartIdx
                            val sx = sLocal * slotWidth + slotWidth / 2f
                            val sy = yPrice(drawing.start.price)
                            val ex = eLocal * slotWidth + slotWidth / 2f
                            val ey = yPrice(drawing.end.price)
                            drawLine(
                                color = drawingTrendColor,
                                start = Offset(sx, sy),
                                end = Offset(ex, ey),
                                strokeWidth = 2.4f,
                                cap = StrokeCap.Round
                            )
                            if (sx in 0f..plotWidth) drawCircle(color = drawingTrendColor, radius = 4.5f, center = Offset(sx, sy))
                            if (ex in 0f..plotWidth) drawCircle(color = drawingTrendColor, radius = 4.5f, center = Offset(ex, ey))
                        }
                    }
                }

                pendingTrendlineStart?.let { pt ->
                    val pLocal = pt.candleIndex - visibleStartIdx
                    if (pLocal in visibleCandles.indices) {
                        val px = pLocal * slotWidth + slotWidth / 2f
                        val py = yPrice(pt.price)
                        drawCircle(color = drawingTrendColor.copy(alpha = 0.35f), radius = 9f, center = Offset(px, py))
                        drawCircle(color = drawingTrendColor, radius = 4.5f, center = Offset(px, py))
                    }
                }

                // Live LTP Highlighted Green/Red Pill Badge on Right Y-Axis
                val latestClose = candles.last().close
                val ltpY = yPrice(latestClose).coerceIn(plotTop, plotBottom)
                val ltpColor = if (latestClose >= effectivePrevClose) gainColor else lossColor
                drawLine(
                    color = ltpColor.copy(alpha = 0.65f),
                    start = Offset(0f, ltpY),
                    end = Offset(plotWidth, ltpY),
                    strokeWidth = 1.15f,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f, 4f), 0f)
                )
                val ltpLabel = if (showPriceAxis) {
                    Formatters.formatNumber(
                        latestClose,
                        decimals = when {
                            latestClose >= 10000.0 -> 0
                            latestClose >= 1000.0 -> 1
                            else -> 2
                        }
                    )
                } else {
                    "₹" + Formatters.formatNumber(
                        latestClose,
                        decimals = if (latestClose >= 10000.0) 0 else 1
                    )
                }
                val ltpMeasured = textMeasurer.measure(
                    ltpLabel,
                    TextStyle(
                        fontSize = 8.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        fontFeatureSettings = "tnum"
                    )
                )
                val pillH = ltpMeasured.size.height + 5f
                val pillY = (ltpY - pillH / 2f).coerceIn(2f, (pricePaneHeight - pillH).coerceAtLeast(2f))
                if (showPriceAxis) {
                    drawRoundRect(
                        color = ltpColor,
                        topLeft = Offset(plotWidth + 1.5.dp.toPx(), pillY),
                        size = Size((rightAxisWidth - 2.dp.toPx()).coerceAtLeast(22f), pillH),
                        cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
                    )
                    drawText(
                        textLayoutResult = ltpMeasured,
                        topLeft = Offset(plotWidth + 2.5.dp.toPx(), pillY + 2.5f)
                    )
                } else {
                    val floatPillW = ltpMeasured.size.width + 10.dp.toPx()
                    val floatPillX = (plotWidth - floatPillW - 4.dp.toPx()).coerceAtLeast(2.dp.toPx())
                    drawRoundRect(
                        color = ltpColor.copy(alpha = 0.94f),
                        topLeft = Offset(floatPillX, pillY),
                        size = Size(floatPillW, pillH),
                        cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                    )
                    drawText(
                        textLayoutResult = ltpMeasured,
                        topLeft = Offset(floatPillX + 5.dp.toPx(), pillY + 2.5f)
                    )
                }

                // RSI(14) Inline Sub-Pane (used in full-screen view when RSI is enabled)
                if (hasRsiPane && visibleRsi.size == visibleCandles.size) {
                    drawLine(
                        color = gridColor,
                        start = Offset(0f, rsiTop),
                        end = Offset(size.width, rsiTop),
                        strokeWidth = 1.dp.toPx()
                    )

                    fun yRsi(v: Double): Float {
                        val clamped = v.coerceIn(0.0, 100.0).toFloat()
                        return rsiTop + 4f + (rsiHeight - 8f) * (1f - clamped / 100f)
                    }

                    val y70 = yRsi(70.0)
                    val y30 = yRsi(30.0)
                    drawRect(
                        color = rsiLineColor.copy(alpha = 0.06f),
                        topLeft = Offset(0f, y70),
                        size = Size(plotWidth, (y30 - y70).coerceAtLeast(1f))
                    )
                    drawLine(
                        color = lossColor.copy(alpha = 0.45f),
                        start = Offset(0f, y70),
                        end = Offset(plotWidth, y70),
                        strokeWidth = 1f,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(5f, 5f), 0f)
                    )
                    drawLine(
                        color = gainColor.copy(alpha = 0.45f),
                        start = Offset(0f, y30),
                        end = Offset(plotWidth, y30),
                        strokeWidth = 1f,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(5f, 5f), 0f)
                    )

                    val rsiPath = Path()
                    visibleRsi.forEachIndexed { idx, value ->
                        val cx = idx * slotWidth + slotWidth / 2f
                        val cy = yRsi(value)
                        if (idx == 0) rsiPath.moveTo(cx, cy) else rsiPath.lineTo(cx, cy)
                    }
                    drawPath(
                        path = rsiPath,
                        color = rsiLineColor,
                        style = Stroke(width = 2.0f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )

                    if (showPriceAxis) {
                        val m70 = textMeasurer.measure("70", axisTextStyle)
                        val m30 = textMeasurer.measure("30", axisTextStyle)
                        drawText(m70, topLeft = Offset(plotWidth + 5.dp.toPx(), y70 - m70.size.height / 2f))
                        drawText(m30, topLeft = Offset(plotWidth + 5.dp.toPx(), y30 - m30.size.height / 2f))
                    }

                    val lastRsiVal = activeRsi ?: visibleRsi.last()
                    val mRsiTag = textMeasurer.measure(
                        "RSI ${lastRsiVal.roundToInt()}",
                        TextStyle(fontSize = 8.5.sp, fontWeight = FontWeight.Bold, color = rsiLineColor)
                    )
                    drawText(mRsiTag, topLeft = Offset(4.dp.toPx(), rsiTop + 2.dp.toPx()))
                }

                // MACD(12, 26, 9) Inline Sub-Pane (used in full-screen view when MACD is enabled)
                if (hasMacdPane && visibleMacdLine.size == visibleCandles.size) {
                    drawLine(
                        color = gridColor,
                        start = Offset(0f, macdTop),
                        end = Offset(size.width, macdTop),
                        strokeWidth = 1.dp.toPx()
                    )
                    var maxAbs = 0.01
                    visibleMacdLine.forEach { maxAbs = max(maxAbs, abs(it)) }
                    visibleMacdSignal.forEach { maxAbs = max(maxAbs, abs(it)) }
                    visibleMacdHist.forEach { maxAbs = max(maxAbs, abs(it)) }

                    fun yMacd(v: Double): Float {
                        val norm = ((v + maxAbs) / (2.0 * maxAbs)).toFloat().coerceIn(0f, 1f)
                        return macdTop + 4f + (macdHeight - 8f) * (1f - norm)
                    }

                    val yZero = yMacd(0.0)
                    drawLine(
                        color = axisLabelColor.copy(alpha = 0.35f),
                        start = Offset(0f, yZero),
                        end = Offset(plotWidth, yZero),
                        strokeWidth = 1f,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f, 4f), 0f)
                    )

                    if (visibleMacdHist.size == visibleCandles.size) {
                        visibleMacdHist.forEachIndexed { idx, h ->
                            val cx = idx * slotWidth + slotWidth / 2f
                            val hy = yMacd(h)
                            val top = min(yZero, hy)
                            val barH = abs(yZero - hy).coerceAtLeast(1f)
                            drawRect(
                                color = (if (h >= 0.0) gainColor else lossColor).copy(alpha = 0.55f),
                                topLeft = Offset(cx - candleBodyWidth / 2f, top),
                                size = Size(candleBodyWidth, barH)
                            )
                        }
                    }

                    val macdPath = Path()
                    visibleMacdLine.forEachIndexed { idx, v ->
                        val cx = idx * slotWidth + slotWidth / 2f
                        val cy = yMacd(v)
                        if (idx == 0) macdPath.moveTo(cx, cy) else macdPath.lineTo(cx, cy)
                    }
                    drawPath(
                        path = macdPath,
                        color = macdLineColor,
                        style = Stroke(width = 1.9f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )

                    if (visibleMacdSignal.size == visibleCandles.size) {
                        val sigPath = Path()
                        visibleMacdSignal.forEachIndexed { idx, v ->
                            val cx = idx * slotWidth + slotWidth / 2f
                            val cy = yMacd(v)
                            if (idx == 0) sigPath.moveTo(cx, cy) else sigPath.lineTo(cx, cy)
                        }
                        drawPath(
                            path = sigPath,
                            color = macdSignalColor,
                            style = Stroke(width = 1.8f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                        )
                    }

                    val lastMacdVal = activeMacd ?: visibleMacdLine.last()
                    val mMacdTag = textMeasurer.measure(
                        "MACD ${String.format(Locale.US, "%.2f", lastMacdVal)}",
                        TextStyle(fontSize = 8.5.sp, fontWeight = FontWeight.Bold, color = macdLineColor)
                    )
                    drawText(mMacdTag, topLeft = Offset(4.dp.toPx(), macdTop + 2.dp.toPx()))
                }

                // Bottom X-Axis Time Scale
                drawLine(
                    color = gridColor,
                    start = Offset(0f, usableHeight),
                    end = Offset(plotWidth, usableHeight),
                    strokeWidth = 1.dp.toPx()
                )
                val spanSeconds = if (visibleCandles.size >= 2) {
                    (visibleCandles.last().timestampSec - visibleCandles.first().timestampSec).coerceAtLeast(0L)
                } else {
                    0L
                }
                val dateFormatPattern = when {
                    selectedInterval != null -> when (selectedInterval) {
                        ChartCandleInterval.M1,
                        ChartCandleInterval.M5,
                        ChartCandleInterval.M10,
                        ChartCandleInterval.M15,
                        ChartCandleInterval.M30,
                        ChartCandleInterval.H1 -> if (spanSeconds <= 86_400L) "HH:mm" else "dd MMM HH:mm"
                        ChartCandleInterval.D1 -> if (spanSeconds > 365L * 86_400L) "MMM yy" else "dd MMM"
                        ChartCandleInterval.W1 -> if (spanSeconds > 365L * 86_400L) "MMM yy" else "dd MMM"
                    }
                    periodTimeframe == ChartPeriodTimeframe.D1 -> "HH:mm"
                    periodTimeframe == ChartPeriodTimeframe.W1 -> "dd MMM"
                    periodTimeframe == ChartPeriodTimeframe.M1 ||
                        periodTimeframe == ChartPeriodTimeframe.M3 ||
                        periodTimeframe == ChartPeriodTimeframe.M6 ||
                        periodTimeframe == ChartPeriodTimeframe.Y1 -> "dd MMM"
                    periodTimeframe == ChartPeriodTimeframe.Y5 -> "MMM yy"
                    else -> if (timeframe.isIntraday) "HH:mm" else "dd MMM"
                }
                val locale = Locale.Builder().setLanguage("en").setRegion("IN").build()
                val timeFormatter = SimpleDateFormat(dateFormatPattern, locale).apply {
                    timeZone = com.example.util.MarketHoursUtil.IST_TIME_ZONE
                }
                val tickCount = minOf(4, visibleCandles.size)
                for (t in 0 until tickCount) {
                    val idx = if (tickCount == 1) 0 else (t * (visibleCandles.size - 1)) / (tickCount - 1)
                    val cx = idx * slotWidth + slotWidth / 2f
                    val label = timeFormatter.format(Date(visibleCandles[idx].timestampSec * 1000L))
                    val tm = textMeasurer.measure(label, axisTextStyle)
                    val lx = (cx - tm.size.width / 2f).coerceIn(2.dp.toPx(), (plotWidth - tm.size.width - 2.dp.toPx()).coerceAtLeast(2.dp.toPx()))
                    drawText(tm, topLeft = Offset(lx, usableHeight + 3.dp.toPx()))
                }

                // Interactive Crosshair + Dynamic Floating Tooltip & Price/Time Axis Badges (Groww/TradingView style)
                selectedIndex?.let { selIdx ->
                    val localIdx = selIdx - visibleStartIdx
                    if (selIdx in candles.indices && localIdx in visibleCandles.indices) {
                        val selCandle = candles[selIdx]
                        val cx = localIdx * slotWidth + slotWidth / 2f
                        val cy = yPrice(selCandle.close).coerceIn(plotTop, plotBottom)

                        // Vertical & horizontal dashed crosshair lines
                        drawLine(
                            color = crosshairColor,
                            start = Offset(cx, plotTop),
                            end = Offset(cx, usableHeight),
                            strokeWidth = 1.25f,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(5f, 4f), 0f)
                        )
                        drawLine(
                            color = crosshairColor,
                            start = Offset(0f, cy),
                            end = Offset(plotWidth, cy),
                            strokeWidth = 1.25f,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(5f, 4f), 0f)
                        )
                        drawCircle(color = surfaceColor, radius = 6.5f, center = Offset(cx, cy))
                        drawCircle(color = primaryColor, radius = 4.0f, center = Offset(cx, cy))

                        // Right Y-Axis Crosshair Price Pill Badge
                        val snapPriceLabel = Formatters.formatNumber(
                            selCandle.close,
                            decimals = if (selCandle.close >= 10000.0) 1 else 2
                        )
                        val snapPriceMeasured = textMeasurer.measure(
                            snapPriceLabel,
                            TextStyle(
                                fontSize = 8.sp,
                                fontWeight = FontWeight.Bold,
                                color = crosshairBadgeText,
                                fontFeatureSettings = "tnum"
                            )
                        )
                        if (showPriceAxis) {
                            val cpH = snapPriceMeasured.size.height + 5f
                            val cpY = (cy - cpH / 2f).coerceIn(2f, (pricePaneHeight - cpH).coerceAtLeast(2f))
                            drawRoundRect(
                                color = crosshairBadgeBg,
                                topLeft = Offset(plotWidth + 1.5.dp.toPx(), cpY),
                                size = Size((rightAxisWidth - 2.dp.toPx()).coerceAtLeast(22f), cpH),
                                cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
                            )
                            drawText(
                                textLayoutResult = snapPriceMeasured,
                                topLeft = Offset(plotWidth + 2.5.dp.toPx(), cpY + 2.5f)
                            )
                        }

                        // Bottom X-Axis Crosshair Timestamp Pill Badge (dynamic timestamp on inspect)
                        val timeText = Formatters.formatDateTime(selCandle.timestampSec)
                        val timeMeasured = textMeasurer.measure(
                            timeText,
                            TextStyle(
                                fontSize = 8.8.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = crosshairBadgeText,
                                fontFeatureSettings = "tnum"
                            )
                        )
                        val tBadgeW = timeMeasured.size.width + 10.dp.toPx()
                        val tBadgeH = timeMeasured.size.height + 4.dp.toPx()
                        val tBadgeX = (cx - tBadgeW / 2f).coerceIn(2.dp.toPx(), (plotWidth - tBadgeW - 2.dp.toPx()).coerceAtLeast(2.dp.toPx()))
                        val tBadgeY = (usableHeight + 1.dp.toPx()).coerceAtMost((size.height - tBadgeH).coerceAtLeast(0f))
                        drawRoundRect(
                            color = crosshairBadgeBg,
                            topLeft = Offset(tBadgeX, tBadgeY),
                            size = Size(tBadgeW, tBadgeH),
                            cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                        )
                        drawText(
                            textLayoutResult = timeMeasured,
                            topLeft = Offset(tBadgeX + 5.dp.toPx(), tBadgeY + 2.dp.toPx())
                        )

                        // Floating Crosshair Tooltip (shows Timestamp + OHLC + Vol dynamically on touch/drag)
                        val isBullSel = selCandle.close >= selCandle.open
                        val selToneColor = if (isBullSel) gainColor else lossColor
                        val tooltipLine1 = "$timeText  •  Vol ${Formatters.formatVolume(selCandle.volume)}"
                        val tooltipLine2 = "O ${Formatters.formatNumber(selCandle.open)}  H ${Formatters.formatNumber(selCandle.high)}  L ${Formatters.formatNumber(selCandle.low)}  C ${Formatters.formatNumber(selCandle.close)}"
                        val mLine1 = textMeasurer.measure(
                            tooltipLine1,
                            TextStyle(
                                fontSize = 8.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = onSurfaceColor,
                                fontFeatureSettings = "tnum"
                            )
                        )
                        val mLine2 = textMeasurer.measure(
                            tooltipLine2,
                            TextStyle(
                                fontSize = 8.2.sp,
                                fontWeight = FontWeight.Medium,
                                color = selToneColor,
                                fontFeatureSettings = "tnum"
                            )
                        )
                        val tipPadH = 7.dp.toPx()
                        val tipPadV = 4.dp.toPx()
                        val tipW = (max(mLine1.size.width, mLine2.size.width) + tipPadH * 2f)
                            .coerceAtMost((plotWidth - 12.dp.toPx()).coerceAtLeast(80f))
                        val tipH = mLine1.size.height + mLine2.size.height + tipPadV * 2f + 2.dp.toPx()
                        val placeOnLeft = cx > plotWidth * 0.52f
                        val tipX = if (placeOnLeft) {
                            (cx - tipW - 10.dp.toPx()).coerceIn(6.dp.toPx(), (plotWidth - tipW - 6.dp.toPx()).coerceAtLeast(6.dp.toPx()))
                        } else {
                            (cx + 10.dp.toPx()).coerceIn(6.dp.toPx(), (plotWidth - tipW - 6.dp.toPx()).coerceAtLeast(6.dp.toPx()))
                        }
                        val tipY = (plotTop + 4.dp.toPx())
                        drawRoundRect(
                            color = surfaceColor.copy(alpha = 0.94f),
                            topLeft = Offset(tipX, tipY),
                            size = Size(tipW, tipH),
                            cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx())
                        )
                        drawRoundRect(
                            color = gridColor.copy(alpha = 0.9f),
                            topLeft = Offset(tipX, tipY),
                            size = Size(tipW, tipH),
                            cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx()),
                            style = Stroke(width = 0.9.dp.toPx())
                        )
                        drawText(mLine1, topLeft = Offset(tipX + tipPadH, tipY + tipPadV))
                        drawText(mLine2, topLeft = Offset(tipX + tipPadH, tipY + tipPadV + mLine1.size.height + 2.dp.toPx()))
                    }
                }
            }

            // Floating candle time-interval selector at the top of the chart canvas (1m, 5m, 15m, 1h, 1D, 1w)
            val hasStatusPill = !technicalStatusLabel.isNullOrBlank() && technicalStatusScore != null
            val axisToggleReserve = if (onTogglePriceAxis != null) 38.dp else 0.dp
            val axisBaseEnd = if (showPriceAxis) 48.dp else 6.dp
            val rightOverlayReserve = axisBaseEnd + axisToggleReserve +
                (if (hasStatusPill) 76.dp else 0.dp) +
                (if (onToggleFullScreen != null) 28.dp else 0.dp) + 4.dp
            if (onSelectInterval != null) {
                val activeInterval = selectedInterval ?: periodTimeframe?.defaultCandleInterval() ?: ChartCandleInterval.M5
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = surfaceColor.copy(alpha = 0.86f),
                    border = BorderStroke(0.75.dp, marketColors.cardBorder.copy(alpha = 0.7f)),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(start = 4.dp, top = 2.dp, end = rightOverlayReserve)
                        .testTag("chart_interval_selector")
                ) {
                    Row(
                        modifier = Modifier
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 2.dp, vertical = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ChartCandleInterval.entries.forEach { interval ->
                            val isSelected = interval == activeInterval
                            Surface(
                                shape = RoundedCornerShape(4.dp),
                                color = if (isSelected) primaryColor else Color.Transparent,
                                onClick = { onSelectInterval(interval) },
                                modifier = Modifier
                                    .height(18.dp)
                                    .testTag("chart_interval_${interval.name.lowercase()}")
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.padding(horizontal = 6.dp)
                                ) {
                                    Text(
                                        text = interval.label,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = 9.sp,
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                        ),
                                        color = if (isSelected) MaterialTheme.colorScheme.onPrimary else marketColors.subtleText,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Compact, single-line floating legend directly inside the top-left corner of the chart canvas
            if (activeCandle != null) {
                val isBull = activeCandle.close >= activeCandle.open
                val candleColor = if (isBull) gainColor else lossColor
                val legendTopPadding = if (onSelectInterval != null) 24.dp else 2.dp
                Surface(
                    shape = RoundedCornerShape(4.dp),
                    color = surfaceColor.copy(alpha = 0.78f),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(start = 4.dp, top = legendTopPadding, end = if (showPriceAxis) 54.dp else 8.dp)
                        .testTag("chart_ohlc_floating_overlay")
                ) {
                    Row(
                        modifier = Modifier
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 4.dp, vertical = 1.5.dp),
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OhlcTag("O", activeCandle.open, candleColor)
                        OhlcTag("H", activeCandle.high, candleColor)
                        OhlcTag("L", activeCandle.low, candleColor)
                        OhlcTag("C", activeCandle.close, candleColor)
                        if (showVwap && activeVwap != null) {
                            IndicatorLegendItem("VWAP", Formatters.formatNumber(activeVwap), vwapColor)
                        }
                        if (showEma10 && activeEma10 != null) {
                            IndicatorLegendItem("EMA10", Formatters.formatNumber(activeEma10), ema10Color)
                        }
                        if (showEma20 && activeEma20 != null) {
                            IndicatorLegendItem("EMA20", Formatters.formatNumber(activeEma20), ema20Color)
                        }
                        if (showEma50 && activeEma50 != null) {
                            IndicatorLegendItem("EMA50", Formatters.formatNumber(activeEma50), ema50Color)
                        }
                        if (showEma200 && activeEma200 != null) {
                            IndicatorLegendItem("EMA200", Formatters.formatNumber(activeEma200), ema200Color)
                        }
                        if (showSma20 && activeSma20 != null) {
                            IndicatorLegendItem("SMA20", Formatters.formatNumber(activeSma20), sma20Color)
                        }
                        if (showSma50 && activeSma50 != null) {
                            IndicatorLegendItem("SMA50", Formatters.formatNumber(activeSma50), sma50Color)
                        }
                    }
                }
            }

            // Top-Right overlay row: Live consensus TS status pill + Axis/Wide toggle + Fullscreen button
            if (hasStatusPill || onTogglePriceAxis != null || onToggleFullScreen != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(end = if (showPriceAxis) 48.dp else 6.dp, top = 2.dp)
                ) {
                    if (hasStatusPill) {
                        val (pillFg, pillBg) = when {
                            technicalStatusTone > 0 -> gainColor to marketColors.gainContainer
                            technicalStatusTone < 0 -> lossColor to marketColors.lossContainer
                            else -> marketColors.signalAmber to marketColors.signalAmberContainer
                        }
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = pillBg.copy(alpha = 0.94f),
                            border = BorderStroke(0.75.dp, pillFg.copy(alpha = 0.48f)),
                            modifier = Modifier.testTag("chart_ts_status_pill")
                        ) {
                            Text(
                                text = "$technicalStatusScore • $technicalStatusLabel",
                                style = TabularPriceStyle.copy(
                                    fontSize = 8.5.sp,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = pillFg,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                            )
                        }
                    }
                    if (onTogglePriceAxis != null) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = if (!showPriceAxis) primaryColor.copy(alpha = 0.18f) else surfaceColor.copy(alpha = 0.85f),
                            border = BorderStroke(
                                0.75.dp,
                                if (!showPriceAxis) primaryColor.copy(alpha = 0.75f) else marketColors.cardBorder.copy(alpha = 0.75f)
                            ),
                            onClick = onTogglePriceAxis,
                            modifier = Modifier
                                .height(24.dp)
                                .testTag("chart_axis_toggle")
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(horizontal = 6.dp)
                            ) {
                                Text(
                                    text = if (showPriceAxis) "Axis" else "Wide",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 8.5.sp,
                                        fontWeight = FontWeight.Bold
                                    ),
                                    color = if (!showPriceAxis) primaryColor else MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }
                    if (onToggleFullScreen != null) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = surfaceColor.copy(alpha = 0.85f),
                            border = BorderStroke(0.75.dp, marketColors.cardBorder.copy(alpha = 0.75f)),
                            onClick = onToggleFullScreen,
                            modifier = Modifier
                                .size(24.dp)
                                .testTag("chart_fullscreen_toggle")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = if (isFullScreen) Icons.Rounded.CloseFullscreen else Icons.Rounded.OpenInFull,
                                    contentDescription = if (isFullScreen) "Exit full screen chart" else "Expand chart to full screen",
                                    tint = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Compact Reset Zoom chip when user has pinched-to-zoom into candles
            if (isZoomedIn) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = surfaceColor.copy(alpha = 0.88f),
                    border = BorderStroke(0.75.dp, marketColors.cardBorder.copy(alpha = 0.85f)),
                    onClick = {
                        visibleCountFloat = defaultVisibleCandles.toFloat()
                        endIndexFloat = (totalCount - 1).coerceAtLeast(0).toFloat()
                    },
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = if (showPriceAxis) 62.dp else 8.dp, bottom = 24.dp)
                        .testTag("chart_reset_zoom_button")
                ) {
                    Text(
                        text = "Reset Zoom",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 8.5.sp,
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
        }
    }
}

internal fun computeChartPriceBounds(
    candles: List<OhlcCandle>,
    previousClose: Double,
    showVwap: Boolean,
    showSma20: Boolean,
    showSma50: Boolean,
    showEma20: Boolean,
    showEma50: Boolean,
    showPivots: Boolean,
    vwapSeries: List<Double>,
    sma20Series: List<Double>,
    sma50Series: List<Double>,
    ema20Series: List<Double>,
    ema50Series: List<Double>,
    pivotLevels: PivotLevels?,
    supportResistance: SupportResistanceOverlay? = null,
    showSupportResistance: Boolean = true,
    showEma10: Boolean = false,
    showEma200: Boolean = false,
    ema10Series: List<Double> = emptyList(),
    ema200Series: List<Double> = emptyList()
): Pair<Double, Double> {
    if (candles.isEmpty()) return 0.0 to 1.0
    var minP = min(candles.minOf { it.low }, previousClose.takeIf { it > 0.0 } ?: candles.first().low)
    var maxP = max(candles.maxOf { it.high }, previousClose.takeIf { it > 0.0 } ?: candles.first().high)
    if (showVwap && vwapSeries.isNotEmpty()) {
        minP = min(minP, vwapSeries.min())
        maxP = max(maxP, vwapSeries.max())
    }
    if (showSma20 && sma20Series.isNotEmpty()) {
        minP = min(minP, sma20Series.min())
        maxP = max(maxP, sma20Series.max())
    }
    if (showSma50 && sma50Series.isNotEmpty()) {
        minP = min(minP, sma50Series.min())
        maxP = max(maxP, sma50Series.max())
    }
    if (showEma10 && ema10Series.isNotEmpty()) {
        minP = min(minP, ema10Series.min())
        maxP = max(maxP, ema10Series.max())
    }
    if (showEma20 && ema20Series.isNotEmpty()) {
        minP = min(minP, ema20Series.min())
        maxP = max(maxP, ema20Series.max())
    }
    if (showEma50 && ema50Series.isNotEmpty()) {
        minP = min(minP, ema50Series.min())
        maxP = max(maxP, ema50Series.max())
    }
    if (showEma200 && ema200Series.isNotEmpty()) {
        minP = min(minP, ema200Series.min())
        maxP = max(maxP, ema200Series.max())
    }
    val baseSpan = (maxP - minP).coerceAtLeast(0.1)
    if (showSupportResistance && supportResistance != null && !supportResistance.isEmpty) {
        val srPrices = (supportResistance.resistances + supportResistance.supports).map { it.price }
        srPrices.forEach { lvl ->
            if (lvl.isFinite() && lvl in (minP - baseSpan * 0.35)..(maxP + baseSpan * 0.35)) {
                minP = min(minP, lvl)
                maxP = max(maxP, lvl)
            }
        }
    } else if (showPivots && pivotLevels != null && supportResistance == null) {
        listOf(pivotLevels.r2, pivotLevels.r1, pivotLevels.s1, pivotLevels.s2)
            .filter { it.isFinite() && it in (minP - baseSpan * 0.35)..(maxP + baseSpan * 0.35) }
            .forEach { lvl ->
                minP = min(minP, lvl)
                maxP = max(maxP, lvl)
            }
    }
    val span = (maxP - minP).coerceAtLeast(0.1)
    val padBottom = (span * 0.025).coerceAtLeast(0.03)
    val padTop = (span * 0.035).coerceAtLeast(0.03)
    return (minP - padBottom) to (maxP + padTop)
}

@Composable
private fun IndicatorLegendItem(label: String, value: String, color: Color) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.5.dp)
    ) {
        Box(
            modifier = Modifier
                .size(5.dp)
                .clip(CircleShape)
                .background(color)
        )
        Text(
            text = "$label $value",
            style = TabularPriceStyle.copy(fontSize = 9.sp, fontWeight = FontWeight.Medium),
            color = LocalMarketColors.current.subtleText,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
private fun OhlcTag(label: String, value: Double, valueColor: Color) {
    Row(horizontalArrangement = Arrangement.spacedBy(1.5.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Medium),
            color = LocalMarketColors.current.subtleText,
            maxLines = 1,
            softWrap = false
        )
        Text(
            text = Formatters.formatNumber(value),
            style = TabularPriceStyle.copy(fontSize = 9.sp, fontWeight = FontWeight.SemiBold),
            color = valueColor,
            maxLines = 1,
            softWrap = false
        )
    }
}
