package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import com.example.domain.model.OhlcCandle
import com.example.ui.theme.LocalMarketColors

@Composable
fun SparklineChart(
    candles: List<OhlcCandle>,
    previousClose: Double,
    isPositive: Boolean,
    modifier: Modifier = Modifier
) {
    val marketColors = LocalMarketColors.current
    val strokeColor = if (isPositive) marketColors.gain else marketColors.loss
    val baselineColor = marketColors.subtleText.copy(alpha = 0.35f)

    Canvas(modifier = modifier) {
        if (candles.size < 2) return@Canvas

        val prices = candles.map { it.close }
        val minPrice = minOf(prices.min(), previousClose)
        val maxPrice = maxOf(prices.max(), previousClose)
        val span = (maxPrice - minPrice).coerceAtLeast(0.01)

        val w = size.width
        val h = size.height
        val topPad = h * 0.08f
        val drawHeight = h * 0.84f

        fun yFor(price: Double): Float {
            val normalized = ((price - minPrice) / span).toFloat()
            return topPad + drawHeight * (1f - normalized)
        }

        // Previous close dotted reference line
        val baseY = yFor(previousClose)
        drawLine(
            color = baselineColor,
            start = Offset(0f, baseY),
            end = Offset(w, baseY),
            strokeWidth = 1.5f,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)
        )

        val linePath = Path()
        val fillPath = Path()
        val stepX = w / (prices.size - 1).coerceAtLeast(1)

        prices.forEachIndexed { idx, price ->
            val x = idx * stepX
            val y = yFor(price)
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
                    strokeColor.copy(alpha = 0.28f),
                    Color.Transparent
                )
            )
        )

        drawPath(
            path = linePath,
            color = strokeColor,
            style = Stroke(
                width = 3.2f,
                cap = StrokeCap.Round,
                join = StrokeJoin.Round
            )
        )

        // End pulse dot
        val lastX = (prices.size - 1) * stepX
        val lastY = yFor(prices.last())
        drawCircle(
            color = strokeColor.copy(alpha = 0.25f),
            radius = 7f,
            center = Offset(lastX, lastY)
        )
        drawCircle(
            color = strokeColor,
            radius = 3.5f,
            center = Offset(lastX, lastY)
        )
    }
}
