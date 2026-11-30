package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.CandlestickChart
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.FitScreen
import androidx.compose.material.icons.filled.HorizontalRule
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.ShowChart
import androidx.compose.material.icons.filled.Straighten
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.Candle
import com.example.data.model.Stock
import com.example.data.network.TechnicalAnalysisEngine
import com.example.ui.theme.AccentCyan
import com.example.ui.theme.AccentGold
import com.example.ui.theme.AccentPurple
import com.example.ui.theme.BearishRed
import com.example.ui.theme.BearishRedDim
import com.example.ui.theme.BullishGreen
import com.example.ui.theme.BullishGreenDim
import com.example.ui.theme.IndicatorOrange
import com.example.ui.theme.OnPrimaryGreen
import com.example.ui.theme.SurfaceBorder
import com.example.ui.theme.SurfaceDark
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.SurfaceVariantDark
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.ThemeState
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private val GROWW_TIMEFRAMES = listOf("1D", "1W", "1M", "3M", "6M", "1Y", "5Y")

@Composable
fun GrowwLiveChartView(
  stock: Stock,
  candles: List<Candle>,
  selectedTimeframe: String,
  activeOverlays: Set<String>,
  activeDrawingTool: ChartDrawingTool,
  annotations: List<ChartAnnotation>,
  isLoading: Boolean,
  errorMessage: String?,
  onTimeframeChange: (String) -> Unit,
  onToggleOverlay: (String) -> Unit,
  onSelectDrawingTool: (ChartDrawingTool) -> Unit,
  onAddAnnotation: (ChartAnnotation) -> Unit,
  onUndoAnnotation: () -> Unit,
  onClearAnnotations: () -> Unit,
  onRetry: () -> Unit,
  modifier: Modifier = Modifier
) {
  var isCandlestickMode by remember { mutableStateOf(true) }
  var zoomFactor by remember(stock.symbol, selectedTimeframe) { mutableFloatStateOf(1f) }
  var panFraction by remember(stock.symbol, selectedTimeframe) { mutableFloatStateOf(1f) }
  var scrubLocalIdx by remember { mutableIntStateOf(-1) }
  var draftStart by remember { mutableStateOf<Pair<Float, Double>?>(null) }
  var draftEnd by remember { mutableStateOf<Pair<Float, Double>?>(null) }

  LaunchedEffect(candles.size) {
    scrubLocalIdx = -1
    draftStart = null
    draftEnd = null
  }

  val analysis = remember(selectedTimeframe, stock, candles) {
    TechnicalAnalysisEngine.evaluateGrowwChartAnalysis(selectedTimeframe, stock, candles)
  }
  val closes = remember(candles) { candles.map { it.close } }
  val sma20Series = remember(closes) { TechnicalAnalysisEngine.calculateSmaSeries(closes, 20) }
  val sma50Series = remember(closes) { TechnicalAnalysisEngine.calculateSmaSeries(closes, 50) }
  val ema20Series = remember(closes) { TechnicalAnalysisEngine.calculateEmaSeries(closes, 20) }
  val ema50Series = remember(closes) { TechnicalAnalysisEngine.calculateEmaSeries(closes, 50) }
  val vwapSeries = remember(candles) { TechnicalAnalysisEngine.calculateVwapSeries(candles) }
  val rsiSeries = remember(closes) { TechnicalAnalysisEngine.calculateRsiSeries(closes, 14) }
  val macdSeries = remember(closes) { TechnicalAnalysisEngine.calculateMacdSeries(closes) }

  val totalBars = candles.size
  val visibleCount = if (totalBars <= 1) totalBars else max(min(12, totalBars), (totalBars / zoomFactor).roundToInt()).coerceIn(min(12, totalBars), totalBars)
  val maxStartIdx = (totalBars - visibleCount).coerceAtLeast(0)
  val startIdx = (maxStartIdx * panFraction.coerceIn(0f, 1f)).roundToInt().coerceIn(0, maxStartIdx)
  val endIdx = (startIdx + visibleCount).coerceAtMost(totalBars)

  val visibleCandles = if (candles.isNotEmpty()) candles.subList(startIdx, endIdx) else emptyList()
  val periodPositive = analysis.periodSummary.changePercent >= 0.0
  val accentColor = if (periodPositive) BullishGreen else BearishRed
  val accentBg = if (periodPositive) BullishGreenDim else BearishRedDim

  val showSma = activeOverlays.contains("SMA")
  val showEma = activeOverlays.contains("EMA") || activeOverlays.contains("EMA20")
  val showVwap = activeOverlays.contains("VWAP")
  val showRsi = activeOverlays.contains("RSI")
  val showMacd = activeOverlays.contains("MACD")
  val showVol = activeOverlays.contains("VOL") || activeOverlays.contains("Volume")

  val labelTextArgb = TextMuted.toArgb()
  val gridColor = SurfaceBorder.copy(alpha = 0.55f)
  val crosshairColor = AccentCyan
  val sma20Color = AccentCyan
  val sma50Color = AccentPurple
  val ema20Color = AccentGold
  val ema50Color = Color(0xFFEC4899)
  val vwapColor = IndicatorOrange
  val bullColor = BullishGreen
  val bearColor = BearishRed
  val cardSurfaceColor = SurfaceDark

  val scrubbedCandle = if (scrubLocalIdx in visibleCandles.indices) visibleCandles[scrubLocalIdx] else null

  Column(
    modifier = modifier.fillMaxWidth(),
    verticalArrangement = Arrangement.spacedBy(8.dp)
  ) {
    // 1. GROWW-STYLE LIVE PRICE & PERIOD RETURN HERO
    Card(
      shape = RoundedCornerShape(10.dp),
      colors = CardDefaults.cardColors(containerColor = SurfaceDark),
      border = BorderStroke(1.dp, SurfaceBorder),
      modifier = Modifier
        .fillMaxWidth()
        .testTag("groww_live_chart_card")
    ) {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
      ) {
        // Price Row + Exchange/Period Return
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.Top
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
              Text(
                text = if (analysis.periodSummary.latestPrice > 0.0) {
                  "₹${String.format(Locale.US, "%,.2f", analysis.periodSummary.latestPrice)}"
                } else {
                  "₹--"
                },
                color = TextPrimary,
                fontSize = 22.sp,
                fontWeight = FontWeight.ExtraBold,
                modifier = Modifier.testTag("groww_chart_ltp")
              )
              Box(
                modifier = Modifier
                  .clip(RoundedCornerShape(4.dp))
                  .background(accentBg)
                  .padding(horizontal = 5.dp, vertical = 2.dp)
              ) {
                val sign = if (analysis.periodSummary.changeAbs >= 0.0) "+" else ""
                Text(
                  text = "$sign${String.format(Locale.US, "%.2f", analysis.periodSummary.changeAbs)} ($sign${String.format(Locale.US, "%.2f", analysis.periodSummary.changePercent)}%)",
                  color = accentColor,
                  fontSize = 10.5.sp,
                  fontWeight = FontWeight.Bold,
                  modifier = Modifier.testTag("groww_chart_period_return")
                )
              }
            }
            Text(
              text = "${stock.symbol} • ${stock.exchange} • $selectedTimeframe Period Return",
              color = TextSecondary,
              fontSize = 10.sp,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis
            )
          }

          Column(horizontalAlignment = Alignment.End) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
              Box(
                modifier = Modifier
                  .size(6.dp)
                  .clip(CircleShape)
                  .background(if (stock.isRealtimeAuthorized) BullishGreen else AccentGold)
              )
              Text(
                text = if (isLoading) "SYNCING" else "LIVE NSE",
                color = if (isLoading) AccentCyan else BullishGreen,
                fontSize = 8.5.sp,
                fontWeight = FontWeight.ExtraBold
              )
            }
            if (analysis.periodSummary.periodHigh > 0.0) {
              Text(
                text = "H ₹${String.format(Locale.US, "%.1f", analysis.periodSummary.periodHigh)} · L ₹${String.format(Locale.US, "%.1f", analysis.periodSummary.periodLow)}",
                color = TextMuted,
                fontSize = 9.sp,
                fontWeight = FontWeight.SemiBold
              )
            }
          }
        }

        // Scrubbing OHLC HUD when user drags crosshair
        if (scrubbedCandle != null) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .clip(RoundedCornerShape(5.dp))
              .background(SurfaceVariantDark)
              .padding(horizontal = 7.dp, vertical = 3.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
          ) {
            Text(
              text = scrubbedCandle.timeLabel,
              color = AccentCyan,
              fontSize = 9.sp,
              fontWeight = FontWeight.ExtraBold
            )
            Text(
              text = "O ${String.format(Locale.US, "%.1f", scrubbedCandle.open)}  H ${String.format(Locale.US, "%.1f", scrubbedCandle.high)}  L ${String.format(Locale.US, "%.1f", scrubbedCandle.low)}  C ${String.format(Locale.US, "%.1f", scrubbedCandle.close)}",
              color = if (scrubbedCandle.isBullish) BullishGreen else BearishRed,
              fontSize = 9.sp,
              fontWeight = FontWeight.Bold
            )
          }
        }

        // 2. CHART TYPE & DRAWING TOOLS TOOLBAR
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(4.dp),
          verticalAlignment = Alignment.CenterVertically
        ) {
          // Candle / Line Toggle
          ToolbarPill(
            label = if (isCandlestickMode) "Candle" else "Line",
            icon = if (isCandlestickMode) Icons.Default.CandlestickChart else Icons.Default.ShowChart,
            selected = true,
            activeColor = accentColor,
            onClick = { isCandlestickMode = !isCandlestickMode },
            modifier = Modifier.testTag("chart_mode_toggle_btn")
          )

          Box(
            modifier = Modifier
              .width(1.dp)
              .height(16.dp)
              .background(SurfaceBorder)
          )

          // Drawing Tools
          ToolbarPill(
            label = "Cursor",
            icon = Icons.Default.TouchApp,
            selected = activeDrawingTool == ChartDrawingTool.CURSOR,
            activeColor = AccentCyan,
            onClick = { onSelectDrawingTool(ChartDrawingTool.CURSOR) },
            modifier = Modifier.testTag("draw_tool_cursor")
          )
          ToolbarPill(
            label = "Trend",
            icon = Icons.Default.Timeline,
            selected = activeDrawingTool == ChartDrawingTool.TRENDLINE,
            activeColor = AccentGold,
            onClick = { onSelectDrawingTool(ChartDrawingTool.TRENDLINE) },
            modifier = Modifier.testTag("draw_tool_trendline")
          )
          ToolbarPill(
            label = "H-Line",
            icon = Icons.Default.HorizontalRule,
            selected = activeDrawingTool == ChartDrawingTool.HORIZONTAL_LINE,
            activeColor = AccentGold,
            onClick = { onSelectDrawingTool(ChartDrawingTool.HORIZONTAL_LINE) },
            modifier = Modifier.testTag("draw_tool_hline")
          )
          ToolbarPill(
            label = "Measure",
            icon = Icons.Default.Straighten,
            selected = activeDrawingTool == ChartDrawingTool.MEASURE,
            activeColor = AccentPurple,
            onClick = { onSelectDrawingTool(ChartDrawingTool.MEASURE) },
            modifier = Modifier.testTag("draw_tool_measure")
          )

          if (annotations.isNotEmpty()) {
            ToolbarPill(
              label = "Undo",
              icon = Icons.AutoMirrored.Filled.Undo,
              selected = false,
              activeColor = TextPrimary,
              onClick = onUndoAnnotation,
              modifier = Modifier.testTag("draw_tool_undo")
            )
            ToolbarPill(
              label = "Clear",
              icon = Icons.Default.DeleteSweep,
              selected = false,
              activeColor = BearishRed,
              onClick = onClearAnnotations,
              modifier = Modifier.testTag("draw_tool_clear")
            )
          }

          if (zoomFactor > 1.05f) {
            ToolbarPill(
              label = "Fit",
              icon = Icons.Default.FitScreen,
              selected = false,
              activeColor = AccentCyan,
              onClick = {
                zoomFactor = 1f
                panFraction = 1f
              },
              modifier = Modifier.testTag("chart_zoom_fit")
            )
          }
        }

        // 3. MAIN INTERACTIVE CHART CANVAS
        Box(
          modifier = Modifier
            .fillMaxWidth()
            .height(248.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(SurfaceVariantDark)
            .border(0.6.dp, SurfaceBorder, RoundedCornerShape(8.dp))
        ) {
          when {
            isLoading && visibleCandles.isEmpty() -> {
              Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(
                  horizontalAlignment = Alignment.CenterHorizontally,
                  verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                  CircularProgressIndicator(
                    color = AccentCyan,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(22.dp)
                  )
                  Text(
                    text = "Fetching live NSE $selectedTimeframe candles for ${stock.symbol}...",
                    color = TextSecondary,
                    fontSize = 11.sp
                  )
                }
              }
            }

            visibleCandles.isEmpty() -> {
              Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(
                  horizontalAlignment = Alignment.CenterHorizontally,
                  verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                  Text(
                    text = errorMessage ?: "Live NSE $selectedTimeframe chart feed unavailable",
                    color = TextSecondary,
                    fontSize = 11.sp
                  )
                  Row(
                    modifier = Modifier
                      .clip(RoundedCornerShape(6.dp))
                      .background(BullishGreen)
                      .clickable { onRetry() }
                      .padding(horizontal = 12.dp, vertical = 6.dp)
                      .testTag("groww_chart_retry_btn"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                  ) {
                    Icon(
                      imageVector = Icons.Default.Refresh,
                      contentDescription = "Retry",
                      tint = OnPrimaryGreen,
                      modifier = Modifier.size(13.dp)
                    )
                    Text(
                      text = "Retry Live Sync",
                      color = OnPrimaryGreen,
                      fontSize = 11.sp,
                      fontWeight = FontWeight.Bold
                    )
                  }
                }
              }
            }

            else -> {
              // Price range across visible candles + active overlay lines
              var minP = visibleCandles.minOf { it.low }
              var maxP = visibleCandles.maxOf { it.high }
              if (showSma) {
                val slice20 = sma20Series.subList(startIdx, endIdx)
                val slice50 = sma50Series.subList(startIdx, endIdx)
                if (slice20.isNotEmpty()) {
                  minP = min(minP, slice20.min())
                  maxP = max(maxP, slice20.max())
                }
                if (slice50.isNotEmpty()) {
                  minP = min(minP, slice50.min())
                  maxP = max(maxP, slice50.max())
                }
              }
              if (showEma) {
                val slice20 = ema20Series.subList(startIdx, endIdx)
                val slice50 = ema50Series.subList(startIdx, endIdx)
                if (slice20.isNotEmpty()) {
                  minP = min(minP, slice20.min())
                  maxP = max(maxP, slice20.max())
                }
                if (slice50.isNotEmpty()) {
                  minP = min(minP, slice50.min())
                  maxP = max(maxP, slice50.max())
                }
              }
              if (showVwap) {
                val sliceV = vwapSeries.subList(startIdx, endIdx)
                if (sliceV.isNotEmpty()) {
                  minP = min(minP, sliceV.min())
                  maxP = max(maxP, sliceV.max())
                }
              }
              val priceSpan = (maxP - minP).coerceAtLeast(maxP * 0.005).coerceAtLeast(0.5)
              val paddedMin = minP - priceSpan * 0.08
              val paddedMax = maxP + priceSpan * 0.08
              val paddedRange = (paddedMax - paddedMin).coerceAtLeast(0.1)

              Canvas(
                modifier = Modifier
                  .fillMaxSize()
                  .testTag("groww_main_chart_canvas")
                  .pointerInput(totalBars, startIdx, visibleCount, paddedMin, paddedRange, activeDrawingTool) {
                    val rightAxisPx = 56.dp.toPx()
                    val topPadPx = 10.dp.toPx()
                    val bottomAxisPx = 18.dp.toPx()
                    val plotW = (size.width - rightAxisPx - 8f).coerceAtLeast(1f)
                    val plotH = (size.height - topPadPx - bottomAxisPx).coerceAtLeast(1f)

                    fun xToGlobalIndex(x: Float): Float {
                      val clamped = ((x - 4f) / plotW).coerceIn(0f, 1f)
                      return startIdx + clamped * (visibleCount - 1).coerceAtLeast(1)
                    }

                    fun yToPrice(y: Float): Double {
                      val normY = ((y - topPadPx) / plotH).coerceIn(0f, 1f)
                      return paddedMax - normY * paddedRange
                    }

                    awaitEachGesture {
                      val firstDown = awaitFirstDown(requireUnconsumed = false)
                      if (activeDrawingTool != ChartDrawingTool.CURSOR) {
                        val startPoint = xToGlobalIndex(firstDown.position.x) to yToPrice(firstDown.position.y)
                        draftStart = startPoint
                        draftEnd = startPoint
                        while (true) {
                          val event = awaitPointerEvent()
                          val change = event.changes.firstOrNull { it.id == firstDown.id } ?: event.changes.firstOrNull()
                          if (change == null || !change.pressed) {
                            val s = draftStart
                            val e = draftEnd
                            if (s != null && e != null) {
                              when (activeDrawingTool) {
                                ChartDrawingTool.TRENDLINE -> {
                                  if (abs(e.first - s.first) > 0.25f || abs(e.second - s.second) > 0.0) {
                                    onAddAnnotation(
                                      ChartAnnotation.TrendLine(
                                        startIndex = s.first,
                                        startPrice = s.second,
                                        endIndex = e.first,
                                        endPrice = e.second
                                      )
                                    )
                                  }
                                }
                                ChartDrawingTool.HORIZONTAL_LINE -> {
                                  onAddAnnotation(
                                    ChartAnnotation.HorizontalLine(
                                      price = e.second,
                                      label = "S/R ₹${String.format(Locale.US, "%.2f", e.second)}"
                                    )
                                  )
                                }
                                ChartDrawingTool.MEASURE -> {
                                  onAddAnnotation(
                                    ChartAnnotation.MeasureRange(
                                      startIndex = s.first,
                                      startPrice = s.second,
                                      endIndex = e.first,
                                      endPrice = e.second
                                    )
                                  )
                                }
                                ChartDrawingTool.CURSOR -> Unit
                              }
                            }
                            draftStart = null
                            draftEnd = null
                            break
                          }
                          if (change.positionChanged()) {
                            draftEnd = xToGlobalIndex(change.position.x) to yToPrice(change.position.y)
                            change.consume()
                          }
                        }
                      } else {
                        // CURSOR: 2-finger pinch-zoom & pan, 1-finger crosshair scrub
                        while (true) {
                          val event = awaitPointerEvent()
                          val pressed = event.changes.filter { it.pressed }
                          if (pressed.isEmpty()) {
                            break
                          }
                          if (pressed.size >= 2) {
                            val zoomChange = event.calculateZoom()
                            val panChange = event.calculatePan()
                            if (zoomChange != 1f) {
                              zoomFactor = (zoomFactor * zoomChange).coerceIn(1f, (totalBars / 12f).coerceAtLeast(1f))
                            }
                            if (abs(panChange.x) > 0.5f && zoomFactor > 1.02f) {
                              val deltaFrac = -panChange.x / plotW
                              panFraction = (panFraction + deltaFrac).coerceIn(0f, 1f)
                            }
                            pressed.forEach { it.consume() }
                          } else {
                            val pt = pressed.first()
                            val localIdx = (((pt.position.x - 4f) / plotW).coerceIn(0f, 1f) * (visibleCandles.size - 1).coerceAtLeast(0))
                              .roundToInt()
                              .coerceIn(0, (visibleCandles.size - 1).coerceAtLeast(0))
                            scrubLocalIdx = localIdx
                            if (pt.positionChanged()) pt.consume()
                          }
                        }
                      }
                    }
                  }
              ) {
                val rightAxisW = 56.dp.toPx()
                val topPad = 10.dp.toPx()
                val bottomPad = 18.dp.toPx()
                val plotW = (size.width - rightAxisW - 8f).coerceAtLeast(1f)
                val plotH = (size.height - topPad - bottomPad).coerceAtLeast(1f)

                fun priceToY(p: Double): Float {
                  val frac = ((paddedMax - p) / paddedRange).toFloat().coerceIn(-0.2f, 1.2f)
                  return topPad + frac * plotH
                }

                fun localIdxToX(localIdx: Float): Float {
                  val denom = (visibleCandles.size - 1).coerceAtLeast(1).toFloat()
                  val slotW = plotW / visibleCandles.size.coerceAtLeast(1).toFloat()
                  return if (visibleCandles.size == 1) {
                    4f + plotW * 0.5f
                  } else {
                    4f + slotW * 0.5f + (localIdx / denom) * (plotW - slotW)
                  }
                }

                fun globalIdxToX(globalIdx: Float): Float {
                  return localIdxToX(globalIdx - startIdx)
                }

                // Grid lines & right price axis
                val labelPaint = android.graphics.Paint().apply {
                  color = labelTextArgb
                  textSize = 9.sp.toPx()
                  isAntiAlias = true
                }
                for (step in 0..4) {
                  val y = topPad + (plotH * step / 4f)
                  val gridPrice = paddedMax - (paddedRange * step / 4.0)
                  drawLine(
                    color = gridColor,
                    start = Offset(4f, y),
                    end = Offset(plotW + 4f, y),
                    strokeWidth = 0.7.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)
                  )
                  drawContext.canvas.nativeCanvas.drawText(
                    formatAxisPrice(gridPrice),
                    plotW + 8f,
                    y + 3.dp.toPx(),
                    labelPaint
                  )
                }

                // Bottom timestamp axis
                if (visibleCandles.isNotEmpty()) {
                  val indices = listOf(0, visibleCandles.size / 2, visibleCandles.lastIndex).distinct()
                  indices.forEach { idx ->
                    val lbl = visibleCandles[idx].timeLabel
                    val xPos = localIdxToX(idx.toFloat()).coerceIn(6f, plotW - 36f)
                    drawContext.canvas.nativeCanvas.drawText(
                      lbl,
                      xPos,
                      size.height - 4.dp.toPx(),
                      labelPaint
                    )
                  }
                }

                // Volume Bars
                if (showVol) {
                  val maxVol = visibleCandles.maxOfOrNull { it.volume }?.coerceAtLeast(1L) ?: 1L
                  val volZoneH = plotH * 0.22f
                  val slotW = plotW / visibleCandles.size.coerceAtLeast(1).toFloat()
                  val barW = (slotW * 0.62f).coerceIn(1.5f, 12f)
                  visibleCandles.forEachIndexed { idx, c ->
                    val cx = localIdxToX(idx.toFloat())
                    val vh = (c.volume.toFloat() / maxVol.toFloat()) * volZoneH
                    drawRect(
                      color = (if (c.isBullish) bullColor else bearColor).copy(alpha = 0.26f),
                      topLeft = Offset(cx - barW / 2f, topPad + plotH - vh),
                      size = Size(barW, vh)
                    )
                  }
                }

                // Candles OR Groww Smooth Area Line
                if (isCandlestickMode) {
                  val slotW = plotW / visibleCandles.size.coerceAtLeast(1).toFloat()
                  val bodyW = (slotW * 0.64f).coerceIn(2f, 14f)
                  visibleCandles.forEachIndexed { idx, c ->
                    val cx = localIdxToX(idx.toFloat())
                    val cColor = if (c.isBullish) bullColor else bearColor
                    val yHigh = priceToY(c.high)
                    val yLow = priceToY(c.low)
                    val yOpen = priceToY(c.open)
                    val yClose = priceToY(c.close)
                    drawLine(
                      color = cColor,
                      start = Offset(cx, yHigh),
                      end = Offset(cx, yLow),
                      strokeWidth = 1.1.dp.toPx()
                    )
                    val bTop = min(yOpen, yClose)
                    val bHeight = max(abs(yClose - yOpen), 1.5.dp.toPx())
                    drawRect(
                      color = cColor,
                      topLeft = Offset(cx - bodyW / 2f, bTop),
                      size = Size(bodyW, bHeight)
                    )
                  }
                } else if (visibleCandles.isNotEmpty()) {
                  val linePath = Path()
                  val areaPath = Path()
                  visibleCandles.forEachIndexed { idx, c ->
                    val x = localIdxToX(idx.toFloat())
                    val y = priceToY(c.close)
                    if (idx == 0) {
                      linePath.moveTo(x, y)
                      areaPath.moveTo(x, topPad + plotH)
                      areaPath.lineTo(x, y)
                    } else {
                      linePath.lineTo(x, y)
                      areaPath.lineTo(x, y)
                    }
                    if (idx == visibleCandles.lastIndex) {
                      areaPath.lineTo(x, topPad + plotH)
                      areaPath.close()
                    }
                  }
                  drawPath(
                    path = areaPath,
                    brush = Brush.verticalGradient(
                      colors = listOf(accentColor.copy(alpha = 0.28f), accentColor.copy(alpha = 0.01f)),
                      startY = topPad,
                      endY = topPad + plotH
                    )
                  )
                  drawPath(
                    path = linePath,
                    color = accentColor,
                    style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
                  )
                }

                // Indicator Overlay Lines: SMA, EMA, VWAP
                if (showSma) {
                  drawSeriesLine(sma20Series.subList(startIdx, endIdx), sma20Color, ::localIdxToX, ::priceToY, 1.3.dp.toPx())
                  drawSeriesLine(sma50Series.subList(startIdx, endIdx), sma50Color, ::localIdxToX, ::priceToY, 1.3.dp.toPx())
                }
                if (showEma) {
                  drawSeriesLine(ema20Series.subList(startIdx, endIdx), ema20Color, ::localIdxToX, ::priceToY, 1.3.dp.toPx())
                  drawSeriesLine(ema50Series.subList(startIdx, endIdx), ema50Color, ::localIdxToX, ::priceToY, 1.3.dp.toPx())
                }
                if (showVwap) {
                  drawSeriesLine(vwapSeries.subList(startIdx, endIdx), vwapColor, ::localIdxToX, ::priceToY, 1.4.dp.toPx())
                }

                // Live LTP Dashed Reference Line + Axis Pill
                val ltp = analysis.periodSummary.latestPrice
                if (ltp > 0.0) {
                  val ltpY = priceToY(ltp).coerceIn(topPad, topPad + plotH)
                  drawLine(
                    color = accentColor.copy(alpha = 0.8f),
                    start = Offset(4f, ltpY),
                    end = Offset(plotW + 4f, ltpY),
                    strokeWidth = 0.9.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(5f, 4f), 0f)
                  )
                  drawRoundRect(
                    color = accentColor,
                    topLeft = Offset(plotW + 5f, ltpY - 8.dp.toPx()),
                    size = Size(rightAxisW - 7f, 16.dp.toPx()),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(4f, 4f)
                  )
                  val ltpTextPaint = android.graphics.Paint().apply {
                    color = android.graphics.Color.WHITE
                    textSize = 8.5.sp.toPx()
                    isFakeBoldText = true
                    isAntiAlias = true
                  }
                  drawContext.canvas.nativeCanvas.drawText(
                    formatAxisPrice(ltp),
                    plotW + 8f,
                    ltpY + 3.dp.toPx(),
                    ltpTextPaint
                  )
                }

                // Persisted Drawing Annotations
                annotations.forEach { ann ->
                  drawAnnotation(
                    annotation = ann,
                    globalIdxToX = ::globalIdxToX,
                    priceToY = ::priceToY,
                    plotW = plotW,
                    rightAxisW = rightAxisW,
                    cardSurface = cardSurfaceColor
                  )
                }

                // Active Draft Drawing Preview
                val dStart = draftStart
                val dEnd = draftEnd
                if (dStart != null && dEnd != null) {
                  val previewAnn = when (activeDrawingTool) {
                    ChartDrawingTool.TRENDLINE -> ChartAnnotation.TrendLine("draft", dStart.first, dStart.second, dEnd.first, dEnd.second)
                    ChartDrawingTool.HORIZONTAL_LINE -> ChartAnnotation.HorizontalLine("draft", dEnd.second)
                    ChartDrawingTool.MEASURE -> ChartAnnotation.MeasureRange("draft", dStart.first, dStart.second, dEnd.first, dEnd.second)
                    ChartDrawingTool.CURSOR -> null
                  }
                  if (previewAnn != null) {
                    drawAnnotation(
                      annotation = previewAnn,
                      globalIdxToX = ::globalIdxToX,
                      priceToY = ::priceToY,
                      plotW = plotW,
                      rightAxisW = rightAxisW,
                      cardSurface = cardSurfaceColor
                    )
                  }
                }

                // Scrubbing Crosshair
                if (scrubLocalIdx in visibleCandles.indices) {
                  val sc = visibleCandles[scrubLocalIdx]
                  val cx = localIdxToX(scrubLocalIdx.toFloat())
                  val cy = priceToY(sc.close).coerceIn(topPad, topPad + plotH)
                  drawLine(
                    color = crosshairColor.copy(alpha = 0.75f),
                    start = Offset(cx, topPad),
                    end = Offset(cx, topPad + plotH),
                    strokeWidth = 0.9.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f, 4f), 0f)
                  )
                  drawLine(
                    color = crosshairColor.copy(alpha = 0.75f),
                    start = Offset(4f, cy),
                    end = Offset(plotW + 4f, cy),
                    strokeWidth = 0.9.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f, 4f), 0f)
                  )
                  drawCircle(color = crosshairColor, radius = 4.dp.toPx(), center = Offset(cx, cy))
                }
              }
            }
          }
        }

        // 4. SYNCHRONIZED RSI(14) SUB-PANEL
        if (showRsi && visibleCandles.isNotEmpty()) {
          val rsiSlice = rsiSeries.subList(startIdx, endIdx)
          RsiSubChartPanel(
            rsiValues = rsiSlice,
            latestRsi = rsiSlice.lastOrNull() ?: 50.0,
            scrubIndex = scrubLocalIdx
          )
        }

        // 5. SYNCHRONIZED MACD(12, 26, 9) SUB-PANEL
        if (showMacd && visibleCandles.isNotEmpty()) {
          val macdSlice = macdSeries.subList(startIdx, endIdx)
          MacdSubChartPanel(
            macdValues = macdSlice,
            scrubIndex = scrubLocalIdx
          )
        }

        // 6. TIMEFRAME SELECTOR PILLS (1D, 1W, 1M, 3M, 6M, 1Y, 5Y)
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(SurfaceVariantDark)
            .padding(3.dp),
          horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
          GROWW_TIMEFRAMES.forEach { tf ->
            val isSel = selectedTimeframe.equals(tf, ignoreCase = true)
            Box(
              modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(6.dp))
                .background(if (isSel) accentColor else Color.Transparent)
                .clickable { onTimeframeChange(tf) }
                .padding(vertical = 6.dp)
                .testTag("groww_tf_$tf"),
              contentAlignment = Alignment.Center
            ) {
              Text(
                text = tf,
                color = if (isSel) OnPrimaryGreen else TextSecondary,
                fontSize = 10.5.sp,
                fontWeight = if (isSel) FontWeight.ExtraBold else FontWeight.SemiBold,
                maxLines = 1,
                softWrap = false
              )
            }
          }
        }

        // 7. TECHNICAL INDICATOR TOGGLE STRIP (SMA, EMA, VWAP, RSI, MACD, VOL)
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(5.dp),
          verticalAlignment = Alignment.CenterVertically
        ) {
          val indicators = listOf(
            Triple("SMA", showSma, sma20Color),
            Triple("EMA", showEma, ema20Color),
            Triple("VWAP", showVwap, vwapColor),
            Triple("RSI", showRsi, AccentCyan),
            Triple("MACD", showMacd, AccentPurple),
            Triple("VOL", showVol, bullColor)
          )
          indicators.forEach { (name, active, color) ->
            Row(
              modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(if (active) color.copy(alpha = 0.16f) else SurfaceVariantDark)
                .border(
                  0.8.dp,
                  if (active) color else SurfaceBorder,
                  RoundedCornerShape(6.dp)
                )
                .clickable {
                  if (name == "EMA") {
                    if (activeOverlays.contains("EMA20") && !activeOverlays.contains("EMA")) {
                      onToggleOverlay("EMA20")
                    } else {
                      onToggleOverlay("EMA")
                      if (activeOverlays.contains("EMA20")) onToggleOverlay("EMA20")
                    }
                  } else if (name == "VOL") {
                    if (activeOverlays.contains("Volume") && !activeOverlays.contains("VOL")) {
                      onToggleOverlay("Volume")
                    } else {
                      onToggleOverlay("VOL")
                      if (activeOverlays.contains("Volume")) onToggleOverlay("Volume")
                    }
                  } else {
                    onToggleOverlay(name)
                  }
                }
                .padding(horizontal = 8.dp, vertical = 4.dp)
                .testTag("groww_ind_$name"),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
              Box(
                modifier = Modifier
                  .size(6.dp)
                  .clip(CircleShape)
                  .background(if (active) color else TextMuted)
              )
              Text(
                text = name,
                color = if (active) color else TextSecondary,
                fontSize = 9.5.sp,
                fontWeight = FontWeight.Bold
              )
            }
          }
        }
      }
    }

    // 8. TECHNICAL CHART ANALYSIS CARD
    GrowwChartAnalysisCard(
      analysis = analysis,
      userHorizontalLevels = annotations.filterIsInstance<ChartAnnotation.HorizontalLine>(),
      hasCandleData = candles.isNotEmpty()
    )
  }
}

@Composable
private fun ToolbarPill(
  label: String,
  icon: androidx.compose.ui.graphics.vector.ImageVector,
  selected: Boolean,
  activeColor: Color,
  onClick: () -> Unit,
  modifier: Modifier = Modifier
) {
  Row(
    modifier = modifier
      .clip(RoundedCornerShape(5.dp))
      .background(if (selected) activeColor.copy(alpha = 0.18f) else SurfaceVariantDark)
      .border(
        width = 0.7.dp,
        color = if (selected) activeColor else SurfaceBorder,
        shape = RoundedCornerShape(5.dp)
      )
      .clickable { onClick() }
      .padding(horizontal = 6.dp, vertical = 3.5.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(3.dp)
  ) {
    Icon(
      imageVector = icon,
      contentDescription = label,
      tint = if (selected) activeColor else TextSecondary,
      modifier = Modifier.size(11.dp)
    )
    Text(
      text = label,
      color = if (selected) activeColor else TextPrimary,
      fontSize = 9.sp,
      fontWeight = FontWeight.Bold,
      maxLines = 1,
      softWrap = false
    )
  }
}

@Composable
private fun RsiSubChartPanel(
  rsiValues: List<Double>,
  latestRsi: Double,
  scrubIndex: Int
) {
  val lineColor = AccentCyan
  val borderColor = SurfaceBorder
  val badgeColor = when {
    latestRsi >= 70.0 -> BearishRed
    latestRsi <= 30.0 -> BullishGreen
    else -> AccentCyan
  }
  Column(
    modifier = Modifier
      .fillMaxWidth()
      .clip(RoundedCornerShape(6.dp))
      .background(SurfaceVariantDark)
      .border(0.6.dp, borderColor, RoundedCornerShape(6.dp))
      .padding(horizontal = 6.dp, vertical = 4.dp)
      .testTag("groww_rsi_panel")
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically
    ) {
      Text(
        text = "RSI (14)",
        color = TextMuted,
        fontSize = 8.5.sp,
        fontWeight = FontWeight.Bold
      )
      Text(
        text = String.format(Locale.US, "%.1f", if (scrubIndex in rsiValues.indices) rsiValues[scrubIndex] else latestRsi),
        color = badgeColor,
        fontSize = 9.sp,
        fontWeight = FontWeight.ExtraBold
      )
    }
    Spacer(modifier = Modifier.height(2.dp))
    Canvas(
      modifier = Modifier
        .fillMaxWidth()
        .height(48.dp)
    ) {
      val rightPad = 52.dp.toPx()
      val plotW = (size.width - rightPad).coerceAtLeast(1f)
      val y70 = size.height * 0.30f
      val y30 = size.height * 0.70f
      drawLine(
        color = BearishRed.copy(alpha = 0.4f),
        start = Offset(0f, y70),
        end = Offset(plotW, y70),
        strokeWidth = 0.8.dp.toPx(),
        pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f, 4f), 0f)
      )
      drawLine(
        color = BullishGreen.copy(alpha = 0.4f),
        start = Offset(0f, y30),
        end = Offset(plotW, y30),
        strokeWidth = 0.8.dp.toPx(),
        pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f, 4f), 0f)
      )
      if (rsiValues.size >= 2) {
        val path = Path()
        val denom = (rsiValues.size - 1).coerceAtLeast(1).toFloat()
        rsiValues.forEachIndexed { idx, v ->
          val x = (idx / denom) * plotW
          val y = ((100.0 - v.coerceIn(0.0, 100.0)) / 100.0).toFloat() * size.height
          if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path = path, color = lineColor, style = Stroke(width = 1.4.dp.toPx()))
      }
    }
  }
}

@Composable
private fun MacdSubChartPanel(
  macdValues: List<TechnicalAnalysisEngine.MacdSeriesPoint>,
  scrubIndex: Int
) {
  val latest = if (scrubIndex in macdValues.indices) macdValues[scrubIndex] else macdValues.lastOrNull()
  val bullC = BullishGreen
  val bearC = BearishRed
  val macdColor = AccentCyan
  val sigColor = AccentGold

  Column(
    modifier = Modifier
      .fillMaxWidth()
      .clip(RoundedCornerShape(6.dp))
      .background(SurfaceVariantDark)
      .border(0.6.dp, SurfaceBorder, RoundedCornerShape(6.dp))
      .padding(horizontal = 6.dp, vertical = 4.dp)
      .testTag("groww_macd_panel")
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically
    ) {
      Text(
        text = "MACD (12, 26, 9)",
        color = TextMuted,
        fontSize = 8.5.sp,
        fontWeight = FontWeight.Bold
      )
      if (latest != null) {
        Text(
          text = "M ${String.format(Locale.US, "%+.2f", latest.macd)} · S ${String.format(Locale.US, "%+.2f", latest.signal)}",
          color = if (latest.histogram >= 0) bullC else bearC,
          fontSize = 8.5.sp,
          fontWeight = FontWeight.ExtraBold
        )
      }
    }
    Spacer(modifier = Modifier.height(2.dp))
    Canvas(
      modifier = Modifier
        .fillMaxWidth()
        .height(52.dp)
    ) {
      if (macdValues.isEmpty()) return@Canvas
      val rightPad = 52.dp.toPx()
      val plotW = (size.width - rightPad).coerceAtLeast(1f)
      val maxAbs = macdValues.maxOf { max(abs(it.macd), max(abs(it.signal), abs(it.histogram))) }
        .coerceAtLeast(0.1)
      val zeroY = size.height / 2f
      drawLine(
        color = Color.Gray.copy(alpha = 0.4f),
        start = Offset(0f, zeroY),
        end = Offset(plotW, zeroY),
        strokeWidth = 0.8.dp.toPx()
      )
      val slotW = plotW / macdValues.size.coerceAtLeast(1).toFloat()
      val barW = (slotW * 0.58f).coerceIn(1.5f, 8f)
      val denom = (macdValues.size - 1).coerceAtLeast(1).toFloat()

      val mPath = Path()
      val sPath = Path()
      macdValues.forEachIndexed { idx, pt ->
        val x = if (macdValues.size == 1) plotW / 2f else (idx / denom) * plotW
        val histY = zeroY - ((pt.histogram / maxAbs).toFloat() * (size.height * 0.45f))
        val topY = min(zeroY, histY)
        val barH = abs(histY - zeroY).coerceAtLeast(1f)
        drawRect(
          color = (if (pt.histogram >= 0) bullC else bearC).copy(alpha = 0.55f),
          topLeft = Offset(x - barW / 2f, topY),
          size = Size(barW, barH)
        )
        val mY = zeroY - ((pt.macd / maxAbs).toFloat() * (size.height * 0.45f))
        val sY = zeroY - ((pt.signal / maxAbs).toFloat() * (size.height * 0.45f))
        if (idx == 0) {
          mPath.moveTo(x, mY)
          sPath.moveTo(x, sY)
        } else {
          mPath.lineTo(x, mY)
          sPath.lineTo(x, sY)
        }
      }
      drawPath(mPath, color = macdColor, style = Stroke(width = 1.3.dp.toPx()))
      drawPath(sPath, color = sigColor, style = Stroke(width = 1.2.dp.toPx()))
    }
  }
}

private fun DrawScope.drawSeriesLine(
  values: List<Double>,
  color: Color,
  localIdxToX: (Float) -> Float,
  priceToY: (Double) -> Float,
  strokeWidthPx: Float
) {
  if (values.size < 2) return
  val path = Path()
  values.forEachIndexed { idx, v ->
    if (v > 0.0) {
      val x = localIdxToX(idx.toFloat())
      val y = priceToY(v)
      if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
  }
  drawPath(path = path, color = color, style = Stroke(width = strokeWidthPx, cap = StrokeCap.Round))
}

private fun DrawScope.drawAnnotation(
  annotation: ChartAnnotation,
  globalIdxToX: (Float) -> Float,
  priceToY: (Double) -> Float,
  plotW: Float,
  rightAxisW: Float,
  cardSurface: Color
) {
  when (annotation) {
    is ChartAnnotation.TrendLine -> {
      val x1 = globalIdxToX(annotation.startIndex)
      val y1 = priceToY(annotation.startPrice)
      val x2 = globalIdxToX(annotation.endIndex)
      val y2 = priceToY(annotation.endPrice)
      drawLine(
        color = Color(0xFFF59E0B),
        start = Offset(x1, y1),
        end = Offset(x2, y2),
        strokeWidth = 1.8.dp.toPx(),
        cap = StrokeCap.Round
      )
      drawCircle(color = Color(0xFFF59E0B), radius = 3.5.dp.toPx(), center = Offset(x1, y1))
      drawCircle(color = Color(0xFFF59E0B), radius = 3.5.dp.toPx(), center = Offset(x2, y2))
    }

    is ChartAnnotation.HorizontalLine -> {
      val y = priceToY(annotation.price)
      drawLine(
        color = Color(0xFFF59E0B),
        start = Offset(4f, y),
        end = Offset(plotW + 4f, y),
        strokeWidth = 1.4.dp.toPx(),
        pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 4f), 0f)
      )
      drawRoundRect(
        color = Color(0xFFD97706),
        topLeft = Offset(plotW + 5f, y - 7.dp.toPx()),
        size = Size(rightAxisW - 7f, 14.dp.toPx()),
        cornerRadius = androidx.compose.ui.geometry.CornerRadius(4f, 4f)
      )
      val pPaint = android.graphics.Paint().apply {
        color = android.graphics.Color.WHITE
        textSize = 8.sp.toPx()
        isFakeBoldText = true
        isAntiAlias = true
      }
      drawContext.canvas.nativeCanvas.drawText(
        formatAxisPrice(annotation.price),
        plotW + 8f,
        y + 3.dp.toPx(),
        pPaint
      )
    }

    is ChartAnnotation.MeasureRange -> {
      val x1 = globalIdxToX(annotation.startIndex)
      val y1 = priceToY(annotation.startPrice)
      val x2 = globalIdxToX(annotation.endIndex)
      val y2 = priceToY(annotation.endPrice)
      val left = min(x1, x2)
      val top = min(y1, y2)
      val width = abs(x2 - x1).coerceAtLeast(2f)
      val height = abs(y2 - y1).coerceAtLeast(2f)
      val diff = annotation.endPrice - annotation.startPrice
      val pct = if (annotation.startPrice > 0) (diff / annotation.startPrice) * 100.0 else 0.0
      val isUp = diff >= 0.0
      val mColor = if (isUp) Color(0xFF16A34A) else Color(0xFFDC2626)

      drawRect(
        color = mColor.copy(alpha = 0.16f),
        topLeft = Offset(left, top),
        size = Size(width, height)
      )
      drawRect(
        color = mColor.copy(alpha = 0.7f),
        topLeft = Offset(left, top),
        size = Size(width, height),
        style = Stroke(width = 1.dp.toPx())
      )
      val barsCount = abs(annotation.endIndex - annotation.startIndex).roundToInt()
      val label = "${if (isUp) "+" else ""}${String.format(Locale.US, "%.2f", pct)}% (${barsCount}b)"
      val lblX = (left + width / 2f - 32.dp.toPx()).coerceIn(6f, (plotW - 72.dp.toPx()).coerceAtLeast(6f))
      val lblY = (top - 6.dp.toPx()).coerceAtLeast(14.dp.toPx())
      drawRoundRect(
        color = cardSurface.copy(alpha = 0.9f),
        topLeft = Offset(lblX - 4f, lblY - 10.dp.toPx()),
        size = Size(78.dp.toPx(), 14.dp.toPx()),
        cornerRadius = androidx.compose.ui.geometry.CornerRadius(4f, 4f)
      )
      val mPaint = android.graphics.Paint().apply {
        color = mColor.toArgb()
        textSize = 8.5.sp.toPx()
        isFakeBoldText = true
        isAntiAlias = true
      }
      drawContext.canvas.nativeCanvas.drawText(label, lblX, lblY, mPaint)
    }
  }
}

private fun formatAxisPrice(price: Double): String {
  return when {
    price >= 10_000.0 -> String.format(Locale.US, "%.0f", price)
    price >= 100.0 -> String.format(Locale.US, "%.1f", price)
    else -> String.format(Locale.US, "%.2f", price)
  }
}
