package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.model.ChartPeriodTimeframe
import com.example.domain.model.OhlcCandle
import com.example.ui.theme.LocalMarketColors
import com.example.ui.theme.TabularPriceStyle
import com.patrykandpatrick.vico.compose.cartesian.CartesianChartHost
import com.patrykandpatrick.vico.compose.cartesian.axis.rememberBottom
import com.patrykandpatrick.vico.compose.cartesian.axis.rememberEnd
import com.patrykandpatrick.vico.compose.cartesian.layer.rememberColumnCartesianLayer
import com.patrykandpatrick.vico.compose.cartesian.layer.rememberLine
import com.patrykandpatrick.vico.compose.cartesian.layer.rememberLineCartesianLayer
import com.patrykandpatrick.vico.compose.cartesian.rememberCartesianChart
import com.patrykandpatrick.vico.compose.cartesian.rememberVicoScrollState
import com.patrykandpatrick.vico.compose.cartesian.rememberVicoZoomState
import com.patrykandpatrick.vico.compose.common.component.rememberLineComponent
import com.patrykandpatrick.vico.compose.common.component.rememberTextComponent
import com.patrykandpatrick.vico.compose.common.fill
import com.patrykandpatrick.vico.core.cartesian.Scroll
import com.patrykandpatrick.vico.core.cartesian.Zoom
import com.patrykandpatrick.vico.core.cartesian.axis.HorizontalAxis
import com.patrykandpatrick.vico.core.cartesian.axis.VerticalAxis
import com.patrykandpatrick.vico.core.cartesian.data.CartesianChartModelProducer
import com.patrykandpatrick.vico.core.cartesian.data.CartesianLayerRangeProvider
import com.patrykandpatrick.vico.core.cartesian.data.CartesianValueFormatter
import com.patrykandpatrick.vico.core.cartesian.data.columnSeries
import com.patrykandpatrick.vico.core.cartesian.data.lineSeries
import com.patrykandpatrick.vico.core.cartesian.decoration.HorizontalLine
import com.patrykandpatrick.vico.core.cartesian.layer.ColumnCartesianLayer
import com.patrykandpatrick.vico.core.cartesian.layer.LineCartesianLayer
import com.patrykandpatrick.vico.core.common.shape.CorneredShape
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

private const val MAX_VICO_POINTS = 90

/**
 * Compact Vico technical indicator sub-panes integrated directly inside the main chart card:
 * - VWAP: live inline readout bar (VWAP curve itself is overlaid directly on the main price chart)
 * - RSI (14): compact integrated Vico oscillator pane with 70/50/30 reference lines
 * - MACD (12, 26, 9): compact integrated Vico histogram + MACD/Signal combo pane
 */
@Composable
fun VicoTechnicalIndicatorSuite(
    candles: List<OhlcCandle>,
    vwapSeries: List<Double>,
    rsi14Series: List<Double>,
    macdLineSeries: List<Double>,
    macdSignalSeries: List<Double>,
    macdHistogramSeries: List<Double>,
    showVwap: Boolean,
    showRsi: Boolean,
    showMacd: Boolean,
    periodTimeframe: ChartPeriodTimeframe,
    modifier: Modifier = Modifier,
    showOscillators: Boolean = false
) {
    val sliceStart = (candles.size - MAX_VICO_POINTS).coerceAtLeast(0)
    val visibleCandles = remember(candles, sliceStart) {
        if (candles.size > MAX_VICO_POINTS) candles.subList(sliceStart, candles.size) else candles
    }
    val visibleVwap = remember(vwapSeries, sliceStart, visibleCandles.size) {
        alignTrailingSeries(vwapSeries, candles.size, sliceStart)
    }
    val visibleRsi = remember(rsi14Series, sliceStart, visibleCandles.size) {
        alignTrailingSeries(rsi14Series, candles.size, sliceStart)
    }
    val visibleMacdLine = remember(macdLineSeries, sliceStart, visibleCandles.size) {
        alignTrailingSeries(macdLineSeries, candles.size, sliceStart)
    }
    val visibleMacdSignal = remember(macdSignalSeries, sliceStart, visibleCandles.size) {
        alignTrailingSeries(macdSignalSeries, candles.size, sliceStart)
    }
    val visibleMacdHist = remember(macdHistogramSeries, sliceStart, visibleCandles.size) {
        alignTrailingSeries(macdHistogramSeries, candles.size, sliceStart)
    }

    val timeLabels = remember(visibleCandles, periodTimeframe) {
        val pattern = if (periodTimeframe.isIntraday) "HH:mm" else "dd MMM"
        val formatter = SimpleDateFormat(pattern, Locale.forLanguageTag("en-IN")).apply {
            timeZone = com.example.util.MarketHoursUtil.IST_TIME_ZONE
        }
        visibleCandles.map { candle ->
            if (candle.timestampSec > 0L) formatter.format(Date(candle.timestampSec * 1000L)) else " "
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("vico_indicator_suite")
    ) {
        // 1. Evenly spaced 3-column badge row: VWAP | RSI(14) | MACD (zero clipping)
        IndicatorValueBadgeRow(
            candles = visibleCandles,
            vwapSeries = visibleVwap,
            rsiSeries = visibleRsi,
            macdLineSeries = visibleMacdLine,
            macdSignalSeries = visibleMacdSignal,
            macdHistogramSeries = visibleMacdHist
        )

        // 2. Collapsible RSI (14) Vico Pane (64.dp, hidden by default)
        AnimatedVisibility(visible = showOscillators) {
            CompactVicoRsiPane(
                rsiSeries = visibleRsi,
                timeLabels = timeLabels,
                showBottomAxis = false
            )
        }

        // 3. Collapsible MACD (12, 26, 9) Vico Pane (64.dp, hidden by default)
        AnimatedVisibility(visible = showOscillators) {
            CompactVicoMacdPane(
                macdLineSeries = visibleMacdLine,
                macdSignalSeries = visibleMacdSignal,
                macdHistogramSeries = visibleMacdHist,
                timeLabels = timeLabels,
                showBottomAxis = true
            )
        }
    }
}

@Composable
private fun IndicatorValueBadgeRow(
    candles: List<OhlcCandle>,
    vwapSeries: List<Double>,
    rsiSeries: List<Double>,
    macdLineSeries: List<Double>,
    macdSignalSeries: List<Double>,
    macdHistogramSeries: List<Double>
) {
    val marketColors = LocalMarketColors.current
    val latestClose = candles.lastOrNull()?.close?.takeIf { it.isFinite() }
    val latestVwap = vwapSeries.lastOrNull()?.takeIf { it.isFinite() }
    val vwapDiffPct = if (latestClose != null && latestVwap != null && latestVwap > 0.0) {
        ((latestClose - latestVwap) / latestVwap) * 100.0
    } else null
    val isAboveVwap = (vwapDiffPct ?: 0.0) >= 0.0
    val vwapAccent = if (vwapDiffPct == null) marketColors.subtleText else if (isAboveVwap) marketColors.gain else marketColors.loss
    val vwapBg = if (vwapDiffPct == null) {
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
    } else if (isAboveVwap) {
        marketColors.gainContainer.copy(alpha = 0.55f)
    } else {
        marketColors.lossContainer.copy(alpha = 0.55f)
    }

    val latestRsi = rsiSeries.lastOrNull()?.takeIf { it.isFinite() }?.coerceIn(0.0, 100.0)
    val (rsiZone, rsiColor, rsiBg) = when {
        latestRsi == null -> Triple("—", marketColors.subtleText, MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
        latestRsi >= 70.0 -> Triple("Overbought", marketColors.loss, marketColors.lossContainer.copy(alpha = 0.55f))
        latestRsi <= 30.0 -> Triple("Oversold", marketColors.gain, marketColors.gainContainer.copy(alpha = 0.55f))
        latestRsi >= 55.0 -> Triple("Bullish", marketColors.gain, marketColors.gainContainer.copy(alpha = 0.55f))
        latestRsi <= 45.0 -> Triple("Bearish", marketColors.loss, marketColors.lossContainer.copy(alpha = 0.55f))
        else -> Triple("Neutral", marketColors.signalAmber, marketColors.signalAmberContainer.copy(alpha = 0.55f))
    }

    val latestMacd = macdLineSeries.lastOrNull()?.takeIf { it.isFinite() }
    val latestSig = macdSignalSeries.lastOrNull()?.takeIf { it.isFinite() }
    val latestHist = macdHistogramSeries.lastOrNull()?.takeIf { it.isFinite() }
    val macdBull = (latestHist ?: if (latestMacd != null && latestSig != null) latestMacd - latestSig else 0.0) >= 0.0
    val macdColor = if (latestMacd == null) marketColors.subtleText else if (macdBull) marketColors.gain else marketColors.loss
    val macdBg = if (latestMacd == null) {
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
    } else if (macdBull) {
        marketColors.gainContainer.copy(alpha = 0.55f)
    } else {
        marketColors.lossContainer.copy(alpha = 0.55f)
    }
    val macdStatus = when {
        latestMacd == null -> "—"
        macdBull -> "Bullish"
        else -> "Bearish"
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 5.dp)
            .testTag("vico_consolidated_inline_strip"),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IndicatorBadgePill(
            title = "VWAP",
            value = latestVwap?.let { Formatters.formatInr(it) } ?: "—",
            status = vwapDiffPct?.let { Formatters.formatSignedPercent(it) } ?: "—",
            accentColor = vwapAccent,
            containerColor = vwapBg,
            modifier = Modifier
                .weight(1f)
                .testTag("vico_vwap_chart_card")
        )
        IndicatorBadgePill(
            title = "RSI (14)",
            value = latestRsi?.let { String.format(Locale.US, "%.1f", it) } ?: "—",
            status = rsiZone,
            accentColor = rsiColor,
            containerColor = rsiBg,
            modifier = Modifier
                .weight(1f)
                .testTag("vico_rsi_badge_pill")
        )
        IndicatorBadgePill(
            title = "MACD",
            value = latestMacd?.let { String.format(Locale.US, "%.2f", it) } ?: "—",
            status = macdStatus,
            accentColor = macdColor,
            containerColor = macdBg,
            modifier = Modifier
                .weight(1f)
                .testTag("vico_macd_badge_pill")
        )
    }
}

@Composable
private fun IndicatorBadgePill(
    title: String,
    value: String,
    status: String,
    accentColor: Color,
    containerColor: Color,
    modifier: Modifier = Modifier
) {
    val marketColors = LocalMarketColors.current
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = containerColor,
        border = BorderStroke(0.75.dp, accentColor.copy(alpha = 0.35f)),
        modifier = modifier
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(1.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 5.dp, vertical = 5.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 8.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.2.sp
                ),
                color = marketColors.subtleText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = value,
                style = TabularPriceStyle.copy(
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Bold
                ),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = status,
                style = TabularPriceStyle.copy(
                    fontSize = 9.sp,
                    fontWeight = FontWeight.SemiBold
                ),
                color = accentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun InlineDotSeparator() {
    Text(
        text = "•",
        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
        color = LocalMarketColors.current.subtleText
    )
}

@Composable
private fun CompactVwapInlineStrip(
    candles: List<OhlcCandle>,
    vwapSeries: List<Double>
) {
    val marketColors = LocalMarketColors.current
    val latestClose = candles.lastOrNull()?.close?.takeIf { it.isFinite() }
    val latestVwap = vwapSeries.lastOrNull()?.takeIf { it.isFinite() }
    val diffPct = if (latestClose != null && latestVwap != null && latestVwap > 0.0) {
        ((latestClose - latestVwap) / latestVwap) * 100.0
    } else null
    val isAbove = (diffPct ?: 0.0) >= 0.0
    val badgeColor = if (isAbove) marketColors.gain else marketColors.loss
    val badgeBg = if (isAbove) marketColors.gainContainer else marketColors.lossContainer
    val statusText = when {
        diffPct == null -> "On Chart"
        isAbove -> "Above ${Formatters.formatSignedPercent(diffPct)}"
        else -> "Below ${Formatters.formatSignedPercent(diffPct)}"
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("vico_vwap_chart_card")
    ) {
        HorizontalDivider(
            thickness = 0.75.dp,
            color = marketColors.cardBorder.copy(alpha = 0.5f)
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 2.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                CompactLegendItem(
                    label = "VWAP",
                    color = marketColors.vwapCyan,
                    value = latestVwap?.let { Formatters.formatInr(it) } ?: "—"
                )
                CompactLegendItem(
                    label = "LTP",
                    color = MaterialTheme.colorScheme.primary,
                    value = latestClose?.let { Formatters.formatInr(it) } ?: "—"
                )
            }
            Surface(
                shape = RoundedCornerShape(4.dp),
                color = badgeBg
            ) {
                Text(
                    text = statusText,
                    style = TabularPriceStyle.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                    color = badgeColor,
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                )
            }
        }
    }
}

@Composable
private fun CompactVicoRsiPane(
    rsiSeries: List<Double>,
    timeLabels: List<String>,
    showBottomAxis: Boolean
) {
    val marketColors = LocalMarketColors.current
    val sanitizedRsi = remember(rsiSeries) {
        rsiSeries.map { if (it.isFinite()) it.coerceIn(0.0, 100.0) else 50.0 }
    }
    val latestRsi = sanitizedRsi.lastOrNull()
    val (zoneLabel, zoneColor, zoneBg) = when {
        latestRsi == null -> Triple("Neutral", marketColors.signalAmber, marketColors.signalAmberContainer)
        latestRsi >= 70.0 -> Triple("OB", marketColors.loss, marketColors.lossContainer)
        latestRsi <= 30.0 -> Triple("OS", marketColors.gain, marketColors.gainContainer)
        latestRsi >= 55.0 -> Triple("Bullish", marketColors.gain, marketColors.gainContainer)
        latestRsi <= 45.0 -> Triple("Bearish", marketColors.loss, marketColors.lossContainer)
        else -> Triple("Neutral", marketColors.signalAmber, marketColors.signalAmberContainer)
    }
    val rsiAccent = Color(0xFFA78BFA)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("vico_rsi_chart_card")
    ) {
        HorizontalDivider(
            thickness = 0.5.dp,
            color = marketColors.cardBorder.copy(alpha = 0.45f)
        )

        if (sanitizedRsi.size < 2) {
            CompactIndicatorEmptyRow("Loading RSI(14)...")
        } else {
            val modelProducer = remember { CartesianChartModelProducer() }
            LaunchedEffect(sanitizedRsi) {
                modelProducer.runTransaction {
                    lineSeries {
                        series(sanitizedRsi)
                    }
                }
            }

            val rangeProvider = remember {
                CartesianLayerRangeProvider.fixed(minY = 0.0, maxY = 100.0)
            }
            val endFormatter = remember {
                CartesianValueFormatter { _, value, _ ->
                    String.format(Locale.US, "%.0f", value)
                }
            }
            val bottomFormatter = remember(timeLabels) {
                CartesianValueFormatter { _, value, _ ->
                    timeLabels.getOrNull(value.toInt())?.ifBlank { " " } ?: " "
                }
            }

            val axisLabel = rememberTextComponent(
                color = marketColors.subtleText,
                textSize = 8.5.sp
            )
            val subtleGrid = rememberLineComponent(
                fill = fill(marketColors.cardBorder.copy(alpha = 0.25f)),
                thickness = 0.5.dp
            )
            val obLine = rememberLineComponent(
                fill = fill(marketColors.loss.copy(alpha = 0.55f)),
                thickness = 0.75.dp
            )
            val midLine = rememberLineComponent(
                fill = fill(marketColors.subtleText.copy(alpha = 0.35f)),
                thickness = 0.5.dp
            )
            val osLine = rememberLineComponent(
                fill = fill(marketColors.gain.copy(alpha = 0.55f)),
                thickness = 0.75.dp
            )

            val decorations = remember(obLine, midLine, osLine) {
                listOf(
                    HorizontalLine(y = { 70.0 }, line = obLine),
                    HorizontalLine(y = { 50.0 }, line = midLine),
                    HorizontalLine(y = { 30.0 }, line = osLine)
                )
            }

            val bottomAxis = if (showBottomAxis) {
                HorizontalAxis.rememberBottom(
                    label = axisLabel,
                    guideline = null,
                    valueFormatter = bottomFormatter,
                    itemPlacer = HorizontalAxis.ItemPlacer.aligned(spacing = { max(1, timeLabels.size / 4) })
                )
            } else {
                null
            }

            val chart = rememberCartesianChart(
                rememberLineCartesianLayer(
                    lineProvider = LineCartesianLayer.LineProvider.series(
                        LineCartesianLayer.rememberLine(
                            fill = LineCartesianLayer.LineFill.single(fill(rsiAccent)),
                            areaFill = LineCartesianLayer.AreaFill.single(fill(rsiAccent.copy(alpha = 0.12f)))
                        )
                    ),
                    rangeProvider = rangeProvider
                ),
                endAxis = VerticalAxis.rememberEnd(
                    label = axisLabel,
                    guideline = subtleGrid,
                    valueFormatter = endFormatter,
                    itemPlacer = VerticalAxis.ItemPlacer.count({ 3 })
                ),
                bottomAxis = bottomAxis,
                decorations = decorations
            )

            CartesianChartHost(
                chart = chart,
                modelProducer = modelProducer,
                scrollState = rememberVicoScrollState(initialScroll = Scroll.Absolute.End),
                zoomState = rememberVicoZoomState(zoomEnabled = true, initialZoom = Zoom.Content),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp)
                    .testTag("vico_rsi_canvas")
            )
        }
    }
}

@Composable
private fun CompactVicoMacdPane(
    macdLineSeries: List<Double>,
    macdSignalSeries: List<Double>,
    macdHistogramSeries: List<Double>,
    timeLabels: List<String>,
    showBottomAxis: Boolean
) {
    val marketColors = LocalMarketColors.current
    val validCount = min(macdLineSeries.size, min(macdSignalSeries.size, macdHistogramSeries.size))
    val sanitizedMacd = remember(macdLineSeries, validCount) {
        macdLineSeries.take(validCount).map { if (it.isFinite()) it else 0.0 }
    }
    val sanitizedSignal = remember(macdSignalSeries, validCount) {
        macdSignalSeries.take(validCount).map { if (it.isFinite()) it else 0.0 }
    }
    val sanitizedHist = remember(macdHistogramSeries, validCount) {
        macdHistogramSeries.take(validCount).map { if (it.isFinite()) it else 0.0 }
    }
    val positiveHist = remember(sanitizedHist) {
        sanitizedHist.map { if (it > 0.0) it else 0.0 }
    }
    val negativeHist = remember(sanitizedHist) {
        sanitizedHist.map { if (it < 0.0) it else 0.0 }
    }

    val latestMacd = sanitizedMacd.lastOrNull()
    val latestSignal = sanitizedSignal.lastOrNull()
    val latestHist = sanitizedHist.lastOrNull()
    val isBullish = (latestHist ?: 0.0) >= 0.0
    val badgeColor = if (isBullish) marketColors.gain else marketColors.loss
    val badgeBg = if (isBullish) marketColors.gainContainer else marketColors.lossContainer

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("vico_macd_chart_card")
    ) {
        HorizontalDivider(
            thickness = 0.5.dp,
            color = marketColors.cardBorder.copy(alpha = 0.45f)
        )

        if (validCount < 2) {
            CompactIndicatorEmptyRow("Loading MACD(12,26,9)...")
        } else {
            val maxAbs = max(
                sanitizedMacd.maxOf { abs(it) },
                max(sanitizedSignal.maxOf { abs(it) }, sanitizedHist.maxOf { abs(it) })
            ).coerceAtLeast(0.5)
            val bound = maxAbs * 1.12

            val modelProducer = remember { CartesianChartModelProducer() }
            LaunchedEffect(positiveHist, negativeHist, sanitizedMacd, sanitizedSignal) {
                modelProducer.runTransaction {
                    columnSeries {
                        series(positiveHist)
                        series(negativeHist)
                    }
                    lineSeries {
                        series(sanitizedMacd)
                        series(sanitizedSignal)
                    }
                }
            }

            val rangeProvider = remember(bound) {
                CartesianLayerRangeProvider.fixed(minY = -bound, maxY = bound)
            }
            val endFormatter = remember {
                CartesianValueFormatter { _, value, _ ->
                    if (value.isFinite()) String.format(Locale.US, "%.1f", value) else " "
                }
            }
            val bottomFormatter = remember(timeLabels) {
                CartesianValueFormatter { _, value, _ ->
                    timeLabels.getOrNull(value.toInt())?.ifBlank { " " } ?: " "
                }
            }

            val axisLabel = rememberTextComponent(
                color = marketColors.subtleText,
                textSize = 8.5.sp
            )
            val subtleGrid = rememberLineComponent(
                fill = fill(marketColors.cardBorder.copy(alpha = 0.25f)),
                thickness = 0.5.dp
            )
            val zeroLine = rememberLineComponent(
                fill = fill(marketColors.subtleText.copy(alpha = 0.5f)),
                thickness = 0.75.dp
            )
            val positiveBar = rememberLineComponent(
                fill = fill(marketColors.gain.copy(alpha = 0.72f)),
                thickness = 3.dp,
                shape = CorneredShape.rounded(topLeftPercent = 30, topRightPercent = 30)
            )
            val negativeBar = rememberLineComponent(
                fill = fill(marketColors.loss.copy(alpha = 0.72f)),
                thickness = 3.dp,
                shape = CorneredShape.rounded(bottomLeftPercent = 30, bottomRightPercent = 30)
            )

            val decorations = remember(zeroLine) {
                listOf(HorizontalLine(y = { 0.0 }, line = zeroLine))
            }

            val bottomAxis = if (showBottomAxis) {
                HorizontalAxis.rememberBottom(
                    label = axisLabel,
                    guideline = null,
                    valueFormatter = bottomFormatter,
                    itemPlacer = HorizontalAxis.ItemPlacer.aligned(spacing = { max(1, timeLabels.size / 4) })
                )
            } else {
                null
            }

            val chart = rememberCartesianChart(
                rememberColumnCartesianLayer(
                    columnProvider = ColumnCartesianLayer.ColumnProvider.series(
                        positiveBar,
                        negativeBar
                    ),
                    mergeMode = { ColumnCartesianLayer.MergeMode.Stacked },
                    rangeProvider = rangeProvider
                ),
                rememberLineCartesianLayer(
                    lineProvider = LineCartesianLayer.LineProvider.series(
                        LineCartesianLayer.rememberLine(
                            fill = LineCartesianLayer.LineFill.single(fill(marketColors.vwapCyan))
                        ),
                        LineCartesianLayer.rememberLine(
                            fill = LineCartesianLayer.LineFill.single(fill(marketColors.signalAmber))
                        )
                    ),
                    rangeProvider = rangeProvider
                ),
                endAxis = VerticalAxis.rememberEnd(
                    label = axisLabel,
                    guideline = subtleGrid,
                    valueFormatter = endFormatter,
                    itemPlacer = VerticalAxis.ItemPlacer.count({ 3 })
                ),
                bottomAxis = bottomAxis,
                decorations = decorations
            )

            CartesianChartHost(
                chart = chart,
                modelProducer = modelProducer,
                scrollState = rememberVicoScrollState(initialScroll = Scroll.Absolute.End),
                zoomState = rememberVicoZoomState(zoomEnabled = true, initialZoom = Zoom.Content),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp)
                    .testTag("vico_macd_canvas")
            )
        }
    }
}

@Composable
private fun CompactLegendItem(
    label: String,
    color: Color,
    value: String
) {
    val marketColors = LocalMarketColors.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(color)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp, fontWeight = FontWeight.Medium),
            color = marketColors.subtleText,
            maxLines = 1,
            overflow = TextOverflow.Clip
        )
        Text(
            text = value,
            style = TabularPriceStyle.copy(fontSize = 9.5.sp, fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1
        )
    }
}

@Composable
private fun CompactIndicatorEmptyRow(message: String) {
    val marketColors = LocalMarketColors.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(40.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
            color = marketColors.subtleText
        )
    }
}

private fun alignTrailingSeries(
    series: List<Double>,
    totalCandles: Int,
    sliceStart: Int
): List<Double> {
    if (series.isEmpty()) return emptyList()
    return if (series.size >= totalCandles && sliceStart < series.size) {
        series.subList(sliceStart, min(series.size, totalCandles))
    } else if (series.size > MAX_VICO_POINTS) {
        series.takeLast(MAX_VICO_POINTS)
    } else {
        series
    }
}
