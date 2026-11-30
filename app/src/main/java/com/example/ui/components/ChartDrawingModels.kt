package com.example.ui.components

import java.util.UUID

enum class ChartDrawingTool(val label: String) {
  CURSOR("Cursor"),
  TRENDLINE("Trendline"),
  HORIZONTAL_LINE("H-Line"),
  MEASURE("Measure")
}

sealed class ChartAnnotation {
  abstract val id: String

  data class TrendLine(
    override val id: String = UUID.randomUUID().toString(),
    val startIndex: Float,
    val startPrice: Double,
    val endIndex: Float,
    val endPrice: Double
  ) : ChartAnnotation()

  data class HorizontalLine(
    override val id: String = UUID.randomUUID().toString(),
    val price: Double,
    val label: String = ""
  ) : ChartAnnotation()

  data class MeasureRange(
    override val id: String = UUID.randomUUID().toString(),
    val startIndex: Float,
    val startPrice: Double,
    val endIndex: Float,
    val endPrice: Double
  ) : ChartAnnotation()
}
