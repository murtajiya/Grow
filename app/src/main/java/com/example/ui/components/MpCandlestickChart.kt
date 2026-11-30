package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.ShowChart
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.model.Candle
import com.example.data.model.Stock
import com.example.ui.theme.AccentCyan
import com.example.ui.theme.AccentGold
import com.example.ui.theme.BackgroundDark
import com.example.ui.theme.BearishRed
import com.example.ui.theme.BullishGreen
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

/**
 * Model adhering directly to MPAndroidChart's CandleEntry architecture.
 */
data class MpCandleEntry(
  val xIndex: Int,
  val shadowHigh: Double,
  val shadowLow: Double,
  val open: Double,
  val close: Double,
  val volume: Long,
  val timeLabel: String,
  val ema20: Double? = null,
  val ema50: Double? = null,
  val vwap: Double? = null
) {
  val isBullish: Boolean get() = close >= open
  val change: Double get() = close - open
  val changePercent: Double get() = if (open > 0.0) ((close - open) / open) * 100.0 else 0.0
}

/**
 * Configuration and styling adhering to MPAndroidChart's CandleDataSet.
 */
data class MpCandleDataSet(
  val label: String = "Historical Candles",
  val increasingColor: Color = Color(0xFF22C55E), // Bullish Green
  val decreasingColor: Color = Color(0xFFEF4444), // Bearish Red
  val neutralColor: Color = Color(0xFF94A3B8),
  val shadowColorSameAsCandle: Boolean = true,
  val shadowWidthPx: Float = 3f,
  val barSpace: Float = 0.22f, // 22% space between candles
  val highlightColor: Color = Color(0xFF38BDF8), // Cyan crosshairs
  val highlightLineWidth: Float = 2f,
  val showVolumeBars: Boolean = true
)

/**
 * High-performance, fully interactive Candlestick Chart visualization built following
 * the MPAndroidChart architecture with pinch-to-zoom (up to 5x), horizontal pan/drag scrolling,
 * right Y-axis (Price), bottom X-axis (Time), volume sub-panel, peak High/Low tags, and
 * interactive MP MarkerView tooltip for stocks selected from the scanner.
 */
@Composable
fun MpCandlestickChart(
  candles: List<Candle>,
  activeOverlays: Set<String> = setOf("EMA20", "VWAP", "Volume"),
  selectedTimeframe: String = "15m",
  onTimeframeChange: (String) -> Unit = {},
  stockSymbol: String = "",
  stockPrice: Double = 0.0,
  stockChangePercent: Double = 0.0,
  isLoading: Boolean = false,
  errorMessage: String? = null,
  modifier: Modifier = Modifier
) {
  val timeframes = listOf("5m", "10m", "15m", "30m", "1D", "1W")
  val dataSet = remember { MpCandleDataSet() }
  val isDayMode = ThemeState.isDayMode

  // Map domain candles to MP Candle Entries
  val entries = remember(candles) {
    candles.mapIndexed { idx, c ->
      MpCandleEntry(
        xIndex = idx,
        shadowHigh = c.high,
        shadowLow = c.low,
        open = c.open,
        close = c.close,
        volume = c.volume,
        timeLabel = c.timeLabel,
        ema20 = c.ema20,
        ema50 = c.ema50,
        vwap = c.vwap
      )
    }
  }

  // Interactive Viewport State keyed by (symbol, timeframe) so timeframe switch resets cleanly
  var zoomScale by remember(stockSymbol, selectedTimeframe) { mutableFloatStateOf(1.0f) }
  var panOffsetPx by remember(stockSymbol, selectedTimeframe) { mutableFloatStateOf(0f) }
  var highlightedIndex by remember(stockSymbol, selectedTimeframe) { mutableStateOf<Int?>(null) }
  var overlaySet by remember { mutableStateOf(activeOverlays) }

  if (entries.isEmpty()) {
    Column(
      modifier = modifier
        .fillMaxWidth()
        .clip(RoundedCornerShape(14.dp))
        .background(SurfaceDark)
        .border(1.dp, SurfaceBorder, RoundedCornerShape(14.dp))
        .padding(12.dp)
    ) {
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
      ) {
        timeframes.forEach { tf ->
          val isSelected = selectedTimeframe == tf
          Box(
            modifier = Modifier
              .clip(RoundedCornerShape(5.dp))
              .background(if (isSelected) AccentCyan else SurfaceElevated)
              .clickable { onTimeframeChange(tf) }
              .padding(horizontal = 8.dp, vertical = 4.dp)
          ) {
            Text(
              text = tf,
              color = if (isSelected) OnPrimaryGreen else TextSecondary,
              fontSize = 10.sp,
              fontWeight = FontWeight.Bold
            )
          }
        }
      }

      Box(
        modifier = Modifier
          .fillMaxWidth()
          .height(260.dp),
        contentAlignment = Alignment.Center
      ) {
        Column(
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(10.dp),
          modifier = Modifier.padding(horizontal = 16.dp)
        ) {
          if (isLoading) {
            CircularProgressIndicator(
              modifier = Modifier.size(26.dp),
              color = AccentCyan,
              strokeWidth = 2.5.dp
            )
            Text(
              text = "Fetching $selectedTimeframe exchange candles for ${stockSymbol.ifBlank { "stock" }}...",
              color = TextSecondary,
              fontSize = 12.sp,
              textAlign = TextAlign.Center
            )
          } else {
            Text(
              text = errorMessage ?: "No $selectedTimeframe exchange candles available right now.",
              color = if (errorMessage != null) BearishRed else TextSecondary,
              fontSize = 12.sp,
              fontWeight = FontWeight.Medium,
              textAlign = TextAlign.Center
            )
            Box(
              modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(SurfaceVariantDark)
                .border(1.dp, AccentCyan, RoundedCornerShape(6.dp))
                .clickable { onTimeframeChange(selectedTimeframe) }
                .padding(horizontal = 12.dp, vertical = 6.dp)
            ) {
              Text(
                text = "Retry $selectedTimeframe Sync",
                color = AccentCyan,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold
              )
            }
          }
        }
      }
    }
    return
  }

  // Active highlighted or latest entry
  val activeIndex = highlightedIndex?.coerceIn(0, entries.lastIndex) ?: entries.lastIndex
  val activeEntry = entries[activeIndex]

  Column(
    modifier = modifier
      .fillMaxWidth()
      .clip(RoundedCornerShape(14.dp))
      .background(SurfaceDark)
      .border(1.dp, SurfaceBorder, RoundedCornerShape(14.dp))
      .padding(10.dp)
      .testTag("mp_candlestick_chart_${stockSymbol}")
  ) {
    // 1. Top Bar: Stock Title, Current Price, MP Badge, Zoom Controls
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
      ) {
        Box(
          modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(SurfaceVariantDark)
            .border(0.8.dp, AccentCyan.copy(alpha = 0.45f), RoundedCornerShape(6.dp))
            .padding(horizontal = 6.dp, vertical = 3.dp)
        ) {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Icon(
              imageVector = Icons.Default.ShowChart,
              contentDescription = null,
              tint = AccentCyan,
              modifier = Modifier.size(13.dp)
            )
            Text(
              text = "MP CANDLESTICK",
              color = AccentCyan,
              fontSize = 9.5.sp,
              fontWeight = FontWeight.ExtraBold
            )
          }
        }

        if (stockSymbol.isNotBlank()) {
          Text(
            text = stockSymbol,
            color = TextPrimary,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold
          )
        }
      }

      // Zoom Controls: Zoom Out (-), Zoom In (+), Reset (1.0x)
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
      ) {
        // Zoom Level Pill
        Box(
          modifier = Modifier
            .clip(RoundedCornerShape(5.dp))
            .background(SurfaceElevated)
            .padding(horizontal = 6.dp, vertical = 3.dp)
        ) {
          Text(
            text = String.format(Locale.US, "%.1fx", zoomScale),
            color = AccentGold,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold
          )
        }

        // Zoom Out
        IconButton(
          onClick = {
            zoomScale = max(0.8f, zoomScale - 0.35f)
            if (zoomScale <= 1.0f) panOffsetPx = 0f
          },
          modifier = Modifier.size(26.dp)
        ) {
          Icon(Icons.Default.Remove, contentDescription = "Zoom Out", tint = TextSecondary, modifier = Modifier.size(14.dp))
        }

        // Zoom In
        IconButton(
          onClick = {
            zoomScale = min(5.0f, zoomScale + 0.35f)
          },
          modifier = Modifier.size(26.dp)
        ) {
          Icon(Icons.Default.Add, contentDescription = "Zoom In", tint = TextSecondary, modifier = Modifier.size(14.dp))
        }

        // Reset
        IconButton(
          onClick = {
            zoomScale = 1.0f
            panOffsetPx = 0f
            highlightedIndex = null
          },
          modifier = Modifier.size(26.dp)
        ) {
          Icon(Icons.Default.RestartAlt, contentDescription = "Reset Zoom", tint = AccentCyan, modifier = Modifier.size(14.dp))
        }
      }
    }

    Spacer(modifier = Modifier.height(6.dp))

    // 2. MP MarkerView (HUD Tooltip Header)
    Card(
      modifier = Modifier.fillMaxWidth(),
      shape = RoundedCornerShape(8.dp),
      colors = CardDefaults.cardColors(containerColor = SurfaceVariantDark),
      border = androidx.compose.foundation.BorderStroke(0.8.dp, SurfaceBorder)
    ) {
      Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween
        ) {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
              text = activeEntry.timeLabel,
              color = AccentGold,
              fontSize = 10.sp,
              fontWeight = FontWeight.Bold
            )
            Text(text = "•", color = TextMuted, fontSize = 8.sp)
            Text(
              text = if (activeEntry.isBullish) "BULLISH" else "BEARISH",
              color = if (activeEntry.isBullish) BullishGreen else BearishRed,
              fontSize = 9.sp,
              fontWeight = FontWeight.Bold
            )
          }

          // Volume readout
          Text(
            text = "Vol: ${formatVolumeLabel(activeEntry.volume)}",
            color = TextSecondary,
            fontSize = 9.5.sp,
            fontWeight = FontWeight.SemiBold
          )
        }

        Spacer(modifier = Modifier.height(3.dp))

        // OHLC values with MP style coloring
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
          MetricText("O", activeEntry.open, TextPrimary)
          MetricText("H", activeEntry.shadowHigh, BullishGreen)
          MetricText("L", activeEntry.shadowLow, BearishRed)
          MetricText("C", activeEntry.close, if (activeEntry.isBullish) BullishGreen else BearishRed)

          val chg = activeEntry.change
          val chgPct = activeEntry.changePercent
          Text(
            text = "${if (chg >= 0) "+" else ""}${String.format(Locale.US, "%.2f (%.2f%%)", chg, chgPct)}",
            color = if (chg >= 0) BullishGreen else BearishRed,
            fontSize = 9.5.sp,
            fontWeight = FontWeight.Bold
          )
        }
      }
    }

    Spacer(modifier = Modifier.height(6.dp))

    // 3. Timeframe and Overlay Selection Bar
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .horizontalScroll(rememberScrollState()),
      horizontalArrangement = Arrangement.spacedBy(4.dp),
      verticalAlignment = Alignment.CenterVertically
    ) {
      // Timeframe buttons
      timeframes.forEach { tf ->
        val isSelected = selectedTimeframe == tf
        Box(
          modifier = Modifier
            .clip(RoundedCornerShape(5.dp))
            .background(if (isSelected) AccentCyan else SurfaceElevated)
            .clickable { onTimeframeChange(tf) }
            .padding(horizontal = 7.dp, vertical = 3.5.dp)
        ) {
          Text(
            text = tf,
            color = if (isSelected) OnPrimaryGreen else TextSecondary,
            fontSize = 9.5.sp,
            fontWeight = FontWeight.Bold
          )
        }
      }

      Spacer(modifier = Modifier.width(6.dp))
      Box(modifier = Modifier.width(1.dp).height(14.dp).background(SurfaceBorder))
      Spacer(modifier = Modifier.width(6.dp))

      // Overlays: EMA20, EMA50, VWAP, Volume
      val availableOverlays = listOf(
        "EMA20" to AccentCyan,
        "EMA50" to AccentGold,
        "VWAP" to IndicatorOrange,
        "Volume" to Color(0xFF8B5CF6)
      )
      availableOverlays.forEach { (name, color) ->
        val active = overlaySet.contains(name)
        Box(
          modifier = Modifier
            .clip(RoundedCornerShape(5.dp))
            .background(if (active) color.copy(alpha = 0.2f) else SurfaceElevated)
            .border(0.8.dp, if (active) color else Color.Transparent, RoundedCornerShape(5.dp))
            .clickable {
              overlaySet = if (active) overlaySet - name else overlaySet + name
            }
            .padding(horizontal = 6.dp, vertical = 3.5.dp)
        ) {
          Text(
            text = name,
            color = if (active) color else TextMuted,
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold
          )
        }
      }
    }

    Spacer(modifier = Modifier.height(6.dp))

    val chartCanvasBg = if (isDayMode) Color(0xFFF8FAFC) else Color(0xFF070B14)
    val gridLineColor = if (isDayMode) Color(0xFFE2E8F0) else Color(0xFF1E293B)
    val axisTextHex = if (isDayMode) "#475569" else "#94A3B8"
    val timeBadgeBgHex = if (isDayMode) "#E2E8F0" else "#0F172A"
    val timeBadgeTextHex = if (isDayMode) "#0284C7" else "#38BDF8"

    // 4. Primary MPAndroidChart Canvas Viewport with Pinch-Zoom and Pan
    Box(
      modifier = Modifier
        .fillMaxWidth()
        .height(260.dp)
        .clip(RoundedCornerShape(8.dp))
        .background(chartCanvasBg)
        .border(0.8.dp, SurfaceBorder, RoundedCornerShape(8.dp))
        .pointerInput(entries, zoomScale) {
          // Detect pinch-to-zoom and pan gestures
          detectTransformGestures { _, pan, zoom, _ ->
            val newScale = (zoomScale * zoom).coerceIn(0.8f, 5.0f)
            zoomScale = newScale

            val totalContentWidth = size.width * newScale
            val maxPan = max(0f, totalContentWidth - size.width)
            panOffsetPx = (panOffsetPx - pan.x).coerceIn(0f, maxPan)
          }
        }
        .pointerInput(entries, zoomScale, panOffsetPx) {
          // Detect tap / scrub for MP Crosshair Highlight
          detectTapGestures(
            onPress = { offset ->
              val totalContentWidth = size.width * zoomScale
              val slotWidth = totalContentWidth / entries.size
              val adjustedX = offset.x + panOffsetPx
              val idx = (adjustedX / slotWidth).toInt().coerceIn(0, entries.lastIndex)
              highlightedIndex = idx
            }
          )
        }
    ) {
      Canvas(modifier = Modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height

        // Reserved margins for MP Axes: Right 58dp for Y-Axis (Prices), Bottom 22dp for X-Axis (Time)
        val yAxisWidth = 56.dp.toPx()
        val xAxisHeight = 22.dp.toPx()
        val chartWidth = w - yAxisWidth
        val chartHeight = h - xAxisHeight

        // Volume panel height: bottom 22% of chartHeight
        val showVolume = overlaySet.contains("Volume")
        val volumeHeight = if (showVolume) chartHeight * 0.22f else 0f
        val priceChartHeight = chartHeight - volumeHeight

        // Calculate visible candle range based on current zoomScale and panOffsetPx
        val totalVirtualWidth = chartWidth * zoomScale
        val candleSlotWidth = totalVirtualWidth / entries.size
        val candleBodyWidth = max(2.5f, candleSlotWidth * (1f - dataSet.barSpace))

        val startVisibleIdx = ((panOffsetPx / candleSlotWidth).toInt() - 2).coerceIn(0, entries.lastIndex)
        val endVisibleIdx = (((panOffsetPx + chartWidth) / candleSlotWidth).toInt() + 2).coerceIn(0, entries.lastIndex)

        val visibleEntries = entries.subList(startVisibleIdx, min(endVisibleIdx + 1, entries.size))
        if (visibleEntries.isEmpty()) return@Canvas

        // Price Axis scaling (Visible Min and Max with 8% headroom)
        var minPrice = visibleEntries.minOf { it.shadowLow }
        var maxPrice = visibleEntries.maxOf { it.shadowHigh }
        if (minPrice == maxPrice) {
          minPrice *= 0.98
          maxPrice *= 1.02
        }
        val pricePadding = (maxPrice - minPrice) * 0.08
        val effectiveMinPrice = minPrice - pricePadding
        val effectiveMaxPrice = maxPrice + pricePadding
        val priceRange = max(0.01, effectiveMaxPrice - effectiveMinPrice)

        val maxVolume = visibleEntries.maxOfOrNull { it.volume }?.coerceAtLeast(1L) ?: 1L

        fun priceToY(p: Double): Float {
          val normalized = ((effectiveMaxPrice - p) / priceRange).toFloat()
          return (normalized * priceChartHeight).coerceIn(0f, priceChartHeight)
        }

        fun volumeToY(v: Long): Float {
          val fraction = (v.toFloat() / maxVolume.toFloat()).coerceIn(0f, 1f)
          return chartHeight - (fraction * volumeHeight)
        }

        // Draw MP Horizontal Gridlines & Right Y-Axis Price Labels
        val gridSteps = 5
        val dashedEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)

        for (step in 0..gridSteps) {
          val frac = step.toFloat() / gridSteps.toFloat()
          val y = frac * priceChartHeight
          val priceVal = effectiveMaxPrice - (frac * priceRange)

          // Gridline
          drawLine(
            color = gridLineColor,
            start = Offset(0f, y),
            end = Offset(chartWidth, y),
            strokeWidth = 1f,
            pathEffect = dashedEffect
          )

          // Right Y-Axis Label
          drawContext.canvas.nativeCanvas.apply {
            val paint = android.graphics.Paint().apply {
              color = android.graphics.Color.parseColor(axisTextHex)
              textSize = 9.dp.toPx()
              isAntiAlias = true
              textAlign = android.graphics.Paint.Align.LEFT
            }
            drawText(
              String.format(Locale.US, "₹%.2f", priceVal),
              chartWidth + 6.dp.toPx(),
              y + 3.dp.toPx(),
              paint
            )
          }
        }

        // Draw Volume separator line if volume is enabled
        if (showVolume) {
          drawLine(
            color = gridLineColor,
            start = Offset(0f, chartHeight - volumeHeight),
            end = Offset(chartWidth, chartHeight - volumeHeight),
            strokeWidth = 1f,
            pathEffect = dashedEffect
          )
        }

        // Draw Candles & Volume Bars
        var peakHighIdx: Int? = null
        var peakLowIdx: Int? = null
        var highestPrice = Double.MIN_VALUE
        var lowestPrice = Double.MAX_VALUE

        entries.forEachIndexed { i, entry ->
          val centerX = (i * candleSlotWidth + (candleSlotWidth / 2f)) - panOffsetPx

          // Check if within visible bounds (+ margin)
          if (centerX in -candleSlotWidth..(chartWidth + candleSlotWidth)) {
            val isBullish = entry.isBullish
            val candleColor = if (isBullish) dataSet.increasingColor else dataSet.decreasingColor

            if (entry.shadowHigh > highestPrice) {
              highestPrice = entry.shadowHigh
              peakHighIdx = i
            }
            if (entry.shadowLow < lowestPrice) {
              lowestPrice = entry.shadowLow
              peakLowIdx = i
            }

            // 1. Draw Volume bar (bottom)
            if (showVolume) {
              val volTopY = volumeToY(entry.volume)
              val volBarWidth = max(2f, candleBodyWidth * 0.9f)
              drawRect(
                color = candleColor.copy(alpha = 0.40f),
                topLeft = Offset(centerX - (volBarWidth / 2f), volTopY),
                size = Size(volBarWidth, chartHeight - volTopY)
              )
            }

            // 2. Draw Shadow Wick (Vertical line from high to low)
            val wickTopY = priceToY(entry.shadowHigh)
            val wickBottomY = priceToY(entry.shadowLow)
            drawLine(
              color = candleColor,
              start = Offset(centerX, wickTopY),
              end = Offset(centerX, wickBottomY),
              strokeWidth = dataSet.shadowWidthPx
            )

            // 3. Draw Candle Body (Rectangle from open to close)
            val openY = priceToY(entry.open)
            val closeY = priceToY(entry.close)
            val bodyTopY = min(openY, closeY)
            val bodyHeight = max(2f, abs(openY - closeY))

            drawRoundRect(
              color = candleColor,
              topLeft = Offset(centerX - (candleBodyWidth / 2f), bodyTopY),
              size = Size(candleBodyWidth, bodyHeight),
              cornerRadius = CornerRadius(1.5f, 1.5f)
            )
          }
        }

        // Draw Technical Overlays (EMA20, EMA50, VWAP)
        if (overlaySet.contains("EMA20")) {
          drawOverlayLine(entries, panOffsetPx, candleSlotWidth, chartWidth, Color(0xFF38BDF8)) { it.ema20 }
        }
        if (overlaySet.contains("EMA50")) {
          drawOverlayLine(entries, panOffsetPx, candleSlotWidth, chartWidth, Color(0xFFFACC15)) { it.ema50 }
        }
        if (overlaySet.contains("VWAP")) {
          drawOverlayLine(entries, panOffsetPx, candleSlotWidth, chartWidth, IndicatorOrange) { it.vwap }
        }

        // Draw Peak High and Low Markers
        peakHighIdx?.let { idx ->
          val entry = entries[idx]
          val x = (idx * candleSlotWidth + (candleSlotWidth / 2f)) - panOffsetPx
          val y = priceToY(entry.shadowHigh)
          if (x in 20f..(chartWidth - 20f)) {
            drawPeakTag(x, y, "H: ₹${entry.shadowHigh}", isHigh = true, isDayMode = isDayMode)
          }
        }
        peakLowIdx?.let { idx ->
          val entry = entries[idx]
          val x = (idx * candleSlotWidth + (candleSlotWidth / 2f)) - panOffsetPx
          val y = priceToY(entry.shadowLow)
          if (x in 20f..(chartWidth - 20f)) {
            drawPeakTag(x, y, "L: ₹${entry.shadowLow}", isHigh = false, isDayMode = isDayMode)
          }
        }

        // Draw MP Crosshairs & Highlight Tooltip
        highlightedIndex?.let { hIdx ->
          val hEntry = entries.getOrNull(hIdx)
          if (hEntry != null) {
            val hX = (hIdx * candleSlotWidth + (candleSlotWidth / 2f)) - panOffsetPx
            val hY = priceToY(hEntry.close)

            if (hX in 0f..chartWidth) {
              val crosshairEffect = PathEffect.dashPathEffect(floatArrayOf(4f, 4f), 0f)

              // Vertical crosshair line
              drawLine(
                color = dataSet.highlightColor.copy(alpha = 0.85f),
                start = Offset(hX, 0f),
                end = Offset(hX, chartHeight),
                strokeWidth = dataSet.highlightLineWidth,
                pathEffect = crosshairEffect
              )

              // Horizontal crosshair line to Y-axis
              drawLine(
                color = dataSet.highlightColor.copy(alpha = 0.85f),
                start = Offset(0f, hY),
                end = Offset(chartWidth, hY),
                strokeWidth = dataSet.highlightLineWidth,
                pathEffect = crosshairEffect
              )

              // Circle highlight anchor on candle close
              drawCircle(
                color = dataSet.highlightColor,
                radius = 4.dp.toPx(),
                center = Offset(hX, hY)
              )

              // Y-axis Price badge at cursor position
              drawContext.canvas.nativeCanvas.apply {
                val badgePaint = android.graphics.Paint().apply {
                  color = android.graphics.Color.parseColor("#0284C7")
                  style = android.graphics.Paint.Style.FILL
                  isAntiAlias = true
                }
                val textPaint = android.graphics.Paint().apply {
                  color = android.graphics.Color.WHITE
                  textSize = 9.dp.toPx()
                  isAntiAlias = true
                  textAlign = android.graphics.Paint.Align.LEFT
                  isFakeBoldText = true
                }
                val badgeRect = android.graphics.RectF(
                  chartWidth,
                  hY - 8.dp.toPx(),
                  chartWidth + yAxisWidth,
                  hY + 8.dp.toPx()
                )
                drawRoundRect(badgeRect, 4.dp.toPx(), 4.dp.toPx(), badgePaint)
                drawText(
                  String.format(Locale.US, "₹%.2f", hEntry.close),
                  chartWidth + 3.dp.toPx(),
                  hY + 3.dp.toPx(),
                  textPaint
                )
              }

              // X-axis Time badge at cursor position
              drawContext.canvas.nativeCanvas.apply {
                val timeBadgePaint = android.graphics.Paint().apply {
                  color = android.graphics.Color.parseColor(timeBadgeBgHex)
                  style = android.graphics.Paint.Style.FILL
                  isAntiAlias = true
                }
                val timeTextPaint = android.graphics.Paint().apply {
                  color = android.graphics.Color.parseColor(timeBadgeTextHex)
                  textSize = 8.5.dp.toPx()
                  isAntiAlias = true
                  textAlign = android.graphics.Paint.Align.CENTER
                  isFakeBoldText = true
                }
                val badgeW = 46.dp.toPx()
                val badgeH = 14.dp.toPx()
                val badgeL = (hX - badgeW / 2f).coerceIn(0f, chartWidth - badgeW)
                drawRoundRect(
                  android.graphics.RectF(badgeL, chartHeight + 2.dp.toPx(), badgeL + badgeW, chartHeight + 2.dp.toPx() + badgeH),
                  3.dp.toPx(),
                  3.dp.toPx(),
                  timeBadgePaint
                )
                drawText(hEntry.timeLabel, badgeL + (badgeW / 2f), chartHeight + 12.dp.toPx(), timeTextPaint)
              }
            }
          }
        }

        // Draw Bottom X-Axis Time Labels (Formatted interval labels)
        val timeStep = max(1, (entries.size / (6 * zoomScale)).toInt())
        for (i in entries.indices step timeStep) {
          val x = (i * candleSlotWidth + (candleSlotWidth / 2f)) - panOffsetPx
          if (x in 20f..(chartWidth - 20f)) {
            val label = entries[i].timeLabel
            drawContext.canvas.nativeCanvas.apply {
              val paint = android.graphics.Paint().apply {
                color = android.graphics.Color.parseColor(axisTextHex)
                textSize = 8.5.dp.toPx()
                isAntiAlias = true
                textAlign = android.graphics.Paint.Align.CENTER
              }
              drawText(label, x, h - 4.dp.toPx(), paint)
            }
          }
        }
      }
    }

    Spacer(modifier = Modifier.height(6.dp))

    // 5. Bottom Status / Gesture Hint Bar
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically
    ) {
      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Icon(Icons.Default.TouchApp, contentDescription = null, tint = TextMuted, modifier = Modifier.size(12.dp))
        Text(
          text = "Pinch to zoom • Drag to pan • Tap/Scrub for OHLC cursor",
          color = TextMuted,
          fontSize = 9.sp
        )
      }

      Text(
        text = "${entries.size} bars • MP Chart Engine",
        color = TextMuted,
        fontSize = 9.sp
      )
    }
  }
}

/**
 * Quick analysis dialog presenting the MP Candlestick Chart for any stock
 * clicked in the Atlas or Screener tables.
 */
@Composable
fun MpCandlestickChartDialog(
  stock: Stock,
  candles: List<Candle>,
  selectedTimeframe: String,
  onTimeframeChange: (String) -> Unit,
  onDismiss: () -> Unit,
  onOpenFullDetail: (Stock) -> Unit,
  isLoading: Boolean = false,
  errorMessage: String? = null
) {
  Dialog(
    onDismissRequest = onDismiss,
    properties = DialogProperties(usePlatformDefaultWidth = false)
  ) {
    Surface(
      modifier = Modifier
        .fillMaxWidth(0.96f)
        .widthIn(max = 560.dp)
        .clip(RoundedCornerShape(16.dp)),
      color = BackgroundDark,
      border = androidx.compose.foundation.BorderStroke(1.dp, SurfaceBorder)
    ) {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .padding(14.dp)
      ) {
        // Dialog Header with Stock Name & Close Button
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
          ) {
            Box(
              modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(SurfaceVariantDark)
                .border(0.8.dp, SurfaceBorder, RoundedCornerShape(8.dp)),
              contentAlignment = Alignment.Center
            ) {
              Icon(
                imageVector = Icons.Default.ShowChart,
                contentDescription = null,
                tint = BullishGreen,
                modifier = Modifier.size(20.dp)
              )
            }
            Column {
              Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                  text = stock.symbol,
                  color = TextPrimary,
                  fontSize = 15.sp,
                  fontWeight = FontWeight.Bold
                )
                Box(
                  modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(SurfaceElevated)
                    .padding(horizontal = 4.dp, vertical = 1.dp)
                ) {
                  Text(text = stock.exchange, color = AccentGold, fontSize = 8.5.sp, fontWeight = FontWeight.Bold)
                }
              }
              Text(
                text = stock.name,
                color = TextSecondary,
                fontSize = 11.sp,
                maxLines = 1
              )
            }
          }

          Row(verticalAlignment = Alignment.CenterVertically) {
            Column(horizontalAlignment = Alignment.End) {
              Text(
                text = "₹${stock.price}",
                color = TextPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold
              )
              Text(
                text = "${if (stock.changePercent >= 0) "+" else ""}${stock.changePercent}%",
                color = if (stock.changePercent >= 0) BullishGreen else BearishRed,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold
              )
            }
            Spacer(modifier = Modifier.width(6.dp))
            IconButton(onClick = onDismiss, modifier = Modifier.size(30.dp)) {
              Icon(Icons.Default.Close, contentDescription = "Close", tint = TextSecondary, modifier = Modifier.size(18.dp))
            }
          }
        }

        Spacer(modifier = Modifier.height(10.dp))
        HorizontalDivider(color = SurfaceBorder, thickness = 0.8.dp)
        Spacer(modifier = Modifier.height(10.dp))

        // Embed Full MP Candlestick Chart
        MpCandlestickChart(
          candles = candles,
          selectedTimeframe = selectedTimeframe,
          onTimeframeChange = onTimeframeChange,
          stockSymbol = stock.symbol,
          stockPrice = stock.price,
          stockChangePercent = stock.changePercent,
          isLoading = isLoading,
          errorMessage = errorMessage
        )

        Spacer(modifier = Modifier.height(12.dp))

        // Full Screen Details Button
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(SurfaceVariantDark)
            .border(1.dp, AccentCyan, RoundedCornerShape(8.dp))
            .clickable {
              onDismiss()
              onOpenFullDetail(stock)
            }
            .padding(vertical = 9.dp),
          horizontalArrangement = Arrangement.Center,
          verticalAlignment = Alignment.CenterVertically
        ) {
          Icon(
            imageVector = Icons.Default.Fullscreen,
            contentDescription = null,
            tint = AccentCyan,
            modifier = Modifier.size(16.dp)
          )
          Spacer(modifier = Modifier.width(6.dp))
          Text(
            text = "Open Full Stock Detail & Indicator Overlays",
            color = AccentCyan,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Bold
          )
        }
      }
    }
  }
}

// ---------------------------------------------------------------------------
// Helpers
// ---------------------------------------------------------------------------

@Composable
private fun MetricText(label: String, value: Double, color: Color) {
  Row(verticalAlignment = Alignment.CenterVertically) {
    Text(text = "$label: ", color = TextMuted, fontSize = 9.5.sp)
    Text(
      text = "₹${String.format(Locale.US, "%.2f", value)}",
      color = color,
      fontSize = 9.5.sp,
      fontWeight = FontWeight.SemiBold
    )
  }
}

private fun formatVolumeLabel(vol: Long): String {
  return when {
    vol >= 10000000 -> String.format(Locale.US, "%.2f Cr", vol / 10000000.0)
    vol >= 100000 -> String.format(Locale.US, "%.2f L", vol / 100000.0)
    vol >= 1000 -> String.format(Locale.US, "%.1f K", vol / 1000.0)
    else -> vol.toString()
  }
}

private fun DrawScope.drawOverlayLine(
  entries: List<MpCandleEntry>,
  panOffsetPx: Float,
  slotWidth: Float,
  chartWidth: Float,
  color: Color,
  valueExtractor: (MpCandleEntry) -> Double?
) {
  val path = Path()
  var started = false

  // Find min and max for scaling
  val visible = entries.filter {
    val x = (it.xIndex * slotWidth + (slotWidth / 2f)) - panOffsetPx
    x in -slotWidth..(chartWidth + slotWidth)
  }
  if (visible.isEmpty()) return
  val minP = visible.minOf { it.shadowLow } * 0.98
  val maxP = visible.maxOf { it.shadowHigh } * 1.02
  val range = max(0.01, maxP - minP)
  val h = size.height - 22.dp.toPx()

  fun pToY(p: Double): Float {
    return (((maxP - p) / range) * h).toFloat().coerceIn(0f, h)
  }

  entries.forEachIndexed { i, entry ->
    val v = valueExtractor(entry) ?: return@forEachIndexed
    val x = (i * slotWidth + (slotWidth / 2f)) - panOffsetPx
    val y = pToY(v)

    if (!started) {
      path.moveTo(x, y)
      started = true
    } else {
      path.lineTo(x, y)
    }
  }

  if (started) {
    drawPath(path, color = color, style = Stroke(width = 1.6.dp.toPx()))
  }
}

private fun DrawScope.drawPeakTag(
  x: Float,
  y: Float,
  text: String,
  isHigh: Boolean,
  isDayMode: Boolean
) {
  drawContext.canvas.nativeCanvas.apply {
    val bgPaint = android.graphics.Paint().apply {
      this.color = android.graphics.Color.parseColor(if (isDayMode) "#FFFFFF" else "#0F172A")
      style = android.graphics.Paint.Style.FILL
      isAntiAlias = true
    }
    val borderPaint = android.graphics.Paint().apply {
      this.color = if (isHigh) android.graphics.Color.parseColor("#22C55E") else android.graphics.Color.parseColor("#EF4444")
      style = android.graphics.Paint.Style.STROKE
      strokeWidth = 1.dp.toPx()
      isAntiAlias = true
    }
    val textPaint = android.graphics.Paint().apply {
      this.color = if (isHigh) {
        android.graphics.Color.parseColor(if (isDayMode) "#15803D" else "#86EFAC")
      } else {
        android.graphics.Color.parseColor(if (isDayMode) "#DC2626" else "#FCA5A5")
      }
      textSize = 8.dp.toPx()
      isAntiAlias = true
      textAlign = android.graphics.Paint.Align.CENTER
      isFakeBoldText = true
    }

    val tagW = 54.dp.toPx()
    val tagH = 13.dp.toPx()
    val tagY = if (isHigh) (y - tagH - 4.dp.toPx()) else (y + 4.dp.toPx())
    val tagX = (x - tagW / 2f).coerceIn(4f, size.width - tagW - 4f)

    val rect = android.graphics.RectF(tagX, tagY, tagX + tagW, tagY + tagH)
    drawRoundRect(rect, 3.dp.toPx(), 3.dp.toPx(), bgPaint)
    drawRoundRect(rect, 3.dp.toPx(), 3.dp.toPx(), borderPaint)
    drawText(text, tagX + (tagW / 2f), tagY + 9.5.dp.toPx(), textPaint)
  }
}
