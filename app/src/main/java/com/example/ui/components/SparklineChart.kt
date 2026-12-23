package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.domain.model.OhlcCandle
import com.example.ui.theme.LocalMarketColors

private data class SparklineSeriesStats(
    val prices: FloatArray,
    val minPrice: Float,
    val span: Float,
    val safePrevClose: Float
)

@Composable
fun SparklineChart(
    candles: List<OhlcCandle>,
    previousClose: Double,
    isPositive: Boolean,
    modifier: Modifier = Modifier,
    strokeWidth: Dp = 1.6.dp,
    showEndDot: Boolean = true
) {
    val marketColors = LocalMarketColors.current
    val strokeColor = if (isPositive) marketColors.gain else marketColors.loss
    val baselineColor = marketColors.subtleText.copy(alpha = 0.35f)

    val stats = remember(candles, previousClose) {
        if (candles.size < 2) return@remember null
        val finite = ArrayList<Float>(candles.size)
        var minP = Float.POSITIVE_INFINITY
        var maxP = Float.NEGATIVE_INFINITY
        for (c in candles) {
            val v = c.close
            if (v.isFinite() && v > 0.0) {
                val fv = v.toFloat()
                finite.add(fv)
                if (fv < minP) minP = fv
                if (fv > maxP) maxP = fv
            }
        }
        if (finite.size < 2) return@remember null
        val safePrev = if (previousClose.isFinite() && previousClose > 0.0) {
            previousClose.toFloat()
        } else {
            finite.first()
        }
        if (safePrev < minP) minP = safePrev
        if (safePrev > maxP) maxP = safePrev
        val span = (maxP - minP).coerceAtLeast(0.01f)
        SparklineSeriesStats(
            prices = finite.toFloatArray(),
            minPrice = minP,
            span = span,
            safePrevClose = safePrev
        )
    }

    val linePath = remember { Path() }
    val fillPath = remember { Path() }
    val dashEffect = remember { PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f) }

    Canvas(modifier = modifier) {
        val data = stats ?: return@Canvas
        val prices = data.prices
        val minPrice = data.minPrice
        val span = data.span

        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas
        val topPad = h * 0.1f
        val drawHeight = h * 0.8f

        fun yFor(price: Float): Float {
            val normalized = ((price - minPrice) / span).coerceIn(0f, 1f)
            return topPad + drawHeight * (1f - normalized)
        }

        // Previous close dotted reference line
        val baseY = yFor(data.safePrevClose)
        drawLine(
            color = baselineColor,
            start = Offset(0f, baseY),
            end = Offset(w, baseY),
            strokeWidth = 1.2f,
            pathEffect = dashEffect
        )

        linePath.reset()
        fillPath.reset()
        val stepX = w / (prices.size - 1).coerceAtLeast(1)

        for (idx in prices.indices) {
            val x = idx * stepX
            val y = yFor(prices[idx])
            if (idx == 0) {
                linePath.moveTo(x, y)
                fillPath.moveTo(x, h)
                fillPath.lineTo(x, y)
            } else {
                linePath.lineTo(x, y)
                fillPath.lineTo(x, y)
            }
        }
        fillPath.lineTo(w, h)
        fillPath.close()

        drawPath(
            path = fillPath,
            brush = Brush.verticalGradient(
                colors = listOf(
                    strokeColor.copy(alpha = 0.26f),
                    Color.Transparent
                )
            )
        )

        val strokePx = strokeWidth.toPx()
        drawPath(
            path = linePath,
            color = strokeColor,
            style = Stroke(
                width = strokePx,
                cap = StrokeCap.Round,
                join = StrokeJoin.Round
            )
        )

        if (showEndDot) {
            val lastX = (prices.size - 1) * stepX
            val lastY = yFor(prices[prices.lastIndex])
            drawCircle(
                color = strokeColor.copy(alpha = 0.24f),
                radius = strokePx * 2.2f,
                center = Offset(lastX, lastY)
            )
            drawCircle(
                color = strokeColor,
                radius = strokePx * 1.15f,
                center = Offset(lastX, lastY)
            )
        }
    }
}
