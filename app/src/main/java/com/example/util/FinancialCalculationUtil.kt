package com.example.util

import com.example.data.model.FinancialMetricGrowth
import java.util.Locale
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.round

enum class GrowthValueState {
  POSITIVE,
  NEGATIVE,
  ZERO,
  TURNAROUND,
  LOSS,
  NA
}

data class GrowthCellValue(
  val displayText: String,
  val rawPercentage: Double?,
  val state: GrowthValueState
) {
  companion object {
    val NA = GrowthCellValue(
      displayText = "N/A",
      rawPercentage = null,
      state = GrowthValueState.NA
    )
    val TURNAROUND = GrowthCellValue(
      displayText = "Turnaround",
      rawPercentage = null,
      state = GrowthValueState.TURNAROUND
    )
    val LOSS = GrowthCellValue(
      displayText = "Loss",
      rawPercentage = null,
      state = GrowthValueState.LOSS
    )
  }
}

data class FundamentalCellScore(
  val metricName: String,
  val timeframe: String, // "QOQ", "quarterly YOY", "TTM YoY", "YOY"
  val cell: GrowthCellValue,
  val threshold: Double, // 10.0 or 25.0
  val score: Int?, // 1, 0, or null if N/A
  val isPassed: Boolean
)

data class FundamentalMetricScoreRow(
  val metricName: String,
  val threshold: Double,
  val qoqScore: FundamentalCellScore,
  val quarterlyYoYScore: FundamentalCellScore,
  val ttmYoYScore: FundamentalCellScore,
  val yoyScore: FundamentalCellScore,
  val rowPoints: Int,
  val maxRowPoints: Int
)

data class SixteenPointGrowthScore(
  val totalScore: Int,
  val maxPossibleScore: Int, // 16 if all available, or non-null cell count
  val percentage: Double, // 0.0 to 100.0
  val rating: String, // "Strong", "Good", "Average", "Weak", "N/A"
  val rows: List<FundamentalMetricScoreRow>,
  val quarterlyMomentumScore: Int, // out of 8 (QOQ + Quarterly YOY)
  val longTermScore: Int, // out of 8 (TTM YoY + YOY)
  val keyDrivers: List<String>,
  val weaknesses: List<String>,
  val momentumExplanation: String,
  val isAllNa: Boolean,
  val quarterlyMaxScore: Int = 8,
  val longTermMaxScore: Int = 8
)

/**
 * Deterministic mathematical financial calculation utilities for Historical & Quarterly P&L metrics:
 * - Standardized Growth Headers: `QOQ | quarterly YOY | TTM YoY | YOY`
 *   * `QOQ`: ((LatestQuarter - PrevQuarter) / |PrevQuarter|) * 100
 *   * `quarterly YOY`: ((LatestQuarter - SameQuarterLastYear) / |SameQuarterLastYear|) * 100
 *   * `TTM YoY`: ((CurrentTTM - PreviousTTM) / |PreviousTTM|) * 100
 *   * `YOY`: ((LatestAnnual - PrevAnnual) / |PrevAnnual|) * 100
 * - Historical CAGR (10Y / 5Y / 3Y): ((EndValue / StartValue)^(1 / Years) - 1) * 100
 * - Dynamic Operating Profit Margin (OPM): (TTM Operating Profit / TTM Revenue) * 100
 * - Custom 16-Point Fundamental Growth Score (FS):
 *   * Revenue Growth > 10% (4 pts)
 *   * Operating Profit / OPM Growth > 25% (4 pts)
 *   * PAT Growth > 10% (4 pts)
 *   * Diluted EPS Growth > 10% (4 pts)
 * - Edge cases:
 *   * Negative current/ending earnings (EndValue < 0) -> "Loss"
 *   * Negative/Zero-to-Positive transition (StartValue <= 0 && EndValue > 0) -> "Turnaround"
 *   * Missing or invalid inputs -> "N/A"
 * - Conditional Formatting:
 *   * Rounded to 1 decimal place, positive values prefixed with "+"
 *   * Colors: Positive / Turnaround = #10B981, Negative / Loss = #EF4444
 */
object FinancialCalculationUtil {

  const val POSITIVE_HEX = "#10B981"
  const val NEGATIVE_HEX = "#EF4444"
  const val POSITIVE_COLOR_LONG = 0xFF10B981
  const val NEGATIVE_COLOR_LONG = 0xFFEF4444

  val STANDARDIZED_GROWTH_HEADERS = listOf("QOQ", "quarterly YOY", "TTM YoY", "YOY")

  /**
   * Rounds a Double to 1 decimal place deterministically.
   */
  fun roundOneDecimal(value: Double): Double {
    if (value.isNaN() || value.isInfinite()) return 0.0
    return round(value * 10.0) / 10.0
  }

  /**
   * Down from 52-Week High percentage (`H%`):
   * Formula: ((price - high52W) / high52W) * 100.0
   * Negative when trading below 52W high, 0.0 when at 52W high. Returns null if inputs are invalid.
   */
  fun calculateDownFrom52WHighPct(price: Double, high52W: Double): Double? {
    if (!price.isFinite() || !high52W.isFinite() || price <= 0.0 || high52W <= 0.0) return null
    val raw = ((price - high52W) / high52W) * 100.0
    return round(raw * 100.0) / 100.0
  }

  /**
   * Up from 52-Week Low percentage (`L%`):
   * Formula: ((price - low52W) / low52W) * 100.0
   * Positive when trading above 52W low, 0.0 when at 52W low. Returns null if inputs are invalid.
   */
  fun calculateUpFrom52WLowPct(price: Double, low52W: Double): Double? {
    if (!price.isFinite() || !low52W.isFinite() || price <= 0.0 || low52W <= 0.0) return null
    val raw = ((price - low52W) / low52W) * 100.0
    return round(raw * 100.0) / 100.0
  }

  /**
   * Chartink OHLC average price: `(Open + High + Low + Close) / 4`.
   */
  fun calculateOhlc4(open: Double, high: Double, low: Double, close: Double): Double? {
    if (!open.isFinite() || !high.isFinite() || !low.isFinite() || !close.isFinite()) return null
    if (open <= 0.0 || high <= 0.0 || low <= 0.0 || close <= 0.0) return null
    return round(((open + high + low + close) / 4.0) * 100.0) / 100.0
  }

  /**
   * Chartink HLC typical price: `(High + Low + Close) / 3`.
   */
  fun calculateHlc3(high: Double, low: Double, close: Double): Double? {
    if (!high.isFinite() || !low.isFinite() || !close.isFinite()) return null
    if (high <= 0.0 || low <= 0.0 || close <= 0.0) return null
    return round(((high + low + close) / 3.0) * 100.0) / 100.0
  }

  /**
   * Chartink HL median price: `(High + Low) / 2`.
   */
  fun calculateHl2(high: Double, low: Double): Double? {
    if (!high.isFinite() || !low.isFinite()) return null
    if (high <= 0.0 || low <= 0.0) return null
    return round(((high + low) / 2.0) * 100.0) / 100.0
  }

  /**
   * Formats a numeric growth percentage into a [GrowthCellValue] rounded to 1 decimal place,
   * prefixing positive values with `+`.
   */
  fun formatPercentageCell(rawValue: Double?): GrowthCellValue {
    if (rawValue == null || rawValue.isNaN() || rawValue.isInfinite()) {
      return GrowthCellValue.NA
    }
    val rounded = roundOneDecimal(rawValue)
    return when {
      rounded > 0.0 -> GrowthCellValue(
        displayText = String.format(Locale.US, "+%.1f%%", rounded),
        rawPercentage = rounded,
        state = GrowthValueState.POSITIVE
      )
      rounded < 0.0 -> GrowthCellValue(
        displayText = String.format(Locale.US, "%.1f%%", rounded),
        rawPercentage = rounded,
        state = GrowthValueState.NEGATIVE
      )
      else -> GrowthCellValue(
        displayText = "0.0%",
        rawPercentage = 0.0,
        state = GrowthValueState.ZERO
      )
    }
  }

  /**
   * Core deterministic period-over-period growth formula:
   * Formula: ((currentValue - baseValue) / |baseValue|) * 100.0
   *
   * Handles negative/zero values strictly:
   * - If [currentValue] < 0 -> `Loss`
   * - If [baseValue] <= 0 and [currentValue] > 0 -> `Turnaround`
   * - If [baseValue] == null or [currentValue] == null or [baseValue] <= 0 -> `N/A`
   */
  fun calculatePeriodGrowth(
    baseValue: Double?,
    currentValue: Double?
  ): GrowthCellValue {
    if (baseValue == null || currentValue == null ||
      baseValue.isNaN() || currentValue.isNaN() ||
      baseValue.isInfinite() || currentValue.isInfinite()
    ) {
      return GrowthCellValue.NA
    }

    if (currentValue < 0.0) {
      return GrowthCellValue.LOSS
    }

    if (baseValue <= 0.0 && currentValue > 0.0) {
      return GrowthCellValue.TURNAROUND
    }

    if (baseValue <= 0.0) {
      return GrowthCellValue.NA
    }

    val pct = ((currentValue - baseValue) / abs(baseValue)) * 100.0
    return formatPercentageCell(pct)
  }

  /**
   * Calculates Quarter-on-Quarter (`QOQ`) growth from [prevQuarterValue] ($Q_{t-1}$) to [latestQuarterValue] ($Q_t$):
   * Formula: ((latestQuarterValue - prevQuarterValue) / |prevQuarterValue|) * 100.0
   */
  fun calculateQoQ(
    prevQuarterValue: Double?,
    latestQuarterValue: Double?
  ): GrowthCellValue = calculatePeriodGrowth(prevQuarterValue, latestQuarterValue)

  /**
   * Calculates Quarterly Year-on-Year (`quarterly YOY`) growth from [sameQuarterPrevYearValue] ($Q_{t-4}$)
   * to [latestQuarterValue] ($Q_t$):
   * Formula: ((latestQuarterValue - sameQuarterPrevYearValue) / |sameQuarterPrevYearValue|) * 100.0
   */
  fun calculateQuarterlyYoY(
    sameQuarterPrevYearValue: Double?,
    latestQuarterValue: Double?
  ): GrowthCellValue = calculatePeriodGrowth(sameQuarterPrevYearValue, latestQuarterValue)

  /**
   * Calculates TTM Year-on-Year (`TTM YoY`) growth from [prevTtmValue] and [currTtmValue]:
   * Formula: ((currTtmValue - prevTtmValue) / |prevTtmValue|) * 100.0
   */
  fun calculateTtmYoY(
    prevTtmValue: Double?,
    currTtmValue: Double?
  ): GrowthCellValue = calculatePeriodGrowth(prevTtmValue, currTtmValue)

  /**
   * Calculates Annual Year-on-Year (`YOY`) growth from [prevAnnualValue] ($FY_{t-1}$) to [latestAnnualValue] ($FY_t$):
   * Formula: ((latestAnnualValue - prevAnnualValue) / |prevAnnualValue|) * 100.0
   */
  fun calculateYoY(
    prevAnnualValue: Double?,
    latestAnnualValue: Double?
  ): GrowthCellValue = calculatePeriodGrowth(prevAnnualValue, latestAnnualValue)

  /**
   * Calculates `QOQ` from a chronologically ordered list of quarterly values (oldest to newest).
   */
  fun calculateSeriesQoQ(quarterlyValues: List<Double?>): GrowthCellValue {
    val nonNull = quarterlyValues.filterNotNull()
    if (nonNull.size < 2) return GrowthCellValue.NA
    val latest = nonNull[nonNull.size - 1]
    val prev = nonNull[nonNull.size - 2]
    return calculateQoQ(prev, latest)
  }

  /**
   * Calculates `quarterly YOY` ($Q_t$ vs $Q_{t-4}$) from a chronologically ordered list of quarterly values.
   */
  fun calculateSeriesQuarterlyYoY(quarterlyValues: List<Double?>): GrowthCellValue {
    if (quarterlyValues.size < 5) return GrowthCellValue.NA
    val lastIdx = quarterlyValues.indices.lastOrNull { quarterlyValues[it] != null } ?: return GrowthCellValue.NA
    val yearAgoIdx = lastIdx - 4
    if (yearAgoIdx < 0) return GrowthCellValue.NA
    return calculateQuarterlyYoY(
      sameQuarterPrevYearValue = quarterlyValues[yearAgoIdx],
      latestQuarterValue = quarterlyValues[lastIdx]
    )
  }

  /**
   * Calculates `YOY` ($FY_t$ vs $FY_{t-1}$) from a chronologically ordered list of annual values.
   */
  fun calculateSeriesAnnualYoY(annualValues: List<Double?>): GrowthCellValue {
    val nonNull = annualValues.filterNotNull()
    if (nonNull.size < 2) return GrowthCellValue.NA
    val latest = nonNull[nonNull.size - 1]
    val prev = nonNull[nonNull.size - 2]
    return calculateYoY(prev, latest)
  }

  /**
   * Calculates Compound Annual Growth Rate (CAGR) over [years] periods:
   * Formula: ((endValue / startValue)^(1.0 / years) - 1.0) * 100.0
   */
  fun calculateCagr(
    startValue: Double?,
    endValue: Double?,
    years: Int
  ): GrowthCellValue {
    if (startValue == null || endValue == null || years <= 0 ||
      startValue.isNaN() || endValue.isNaN() ||
      startValue.isInfinite() || endValue.isInfinite()
    ) {
      return GrowthCellValue.NA
    }

    if (endValue < 0.0) {
      return GrowthCellValue.LOSS
    }

    if (startValue <= 0.0 && endValue > 0.0) {
      return GrowthCellValue.TURNAROUND
    }

    if (endValue == 0.0 || startValue <= 0.0) {
      return GrowthCellValue.NA
    }

    val ratio = endValue / startValue
    if (ratio <= 0.0 || ratio.isNaN() || ratio.isInfinite()) {
      return GrowthCellValue.NA
    }

    val cagr = (ratio.pow(1.0 / years.toDouble()) - 1.0) * 100.0
    return formatPercentageCell(cagr)
  }

  /**
   * Calculates CAGR for a series of chronologically ordered annual values (oldest to newest).
   */
  fun calculateSeriesCagr(
    annualValues: List<Double?>,
    years: Int
  ): GrowthCellValue {
    if (years <= 0 || annualValues.size <= years) {
      return GrowthCellValue.NA
    }
    val endIdx = annualValues.lastIndex
    val startIdx = endIdx - years
    if (startIdx < 0) return GrowthCellValue.NA
    return calculateCagr(
      startValue = annualValues[startIdx],
      endValue = annualValues[endIdx],
      years = years
    )
  }

  /**
   * Dynamically calculates Operating Profit Margin (OPM):
   * Formula: (TTM Operating Profit / TTM Revenue) * 100
   * Returns null if TTM Operating Profit or TTM Revenue is unavailable or TTM Revenue <= 0.
   */
  fun calculateOpm(
    ttmOperatingProfit: Double?,
    ttmRevenue: Double?
  ): Double? {
    if (ttmOperatingProfit == null || ttmRevenue == null ||
      ttmOperatingProfit.isNaN() || ttmRevenue.isNaN() ||
      ttmOperatingProfit.isInfinite() || ttmRevenue.isInfinite() ||
      ttmRevenue <= 0.0
    ) {
      return null
    }
    val opm = (ttmOperatingProfit / ttmRevenue) * 100.0
    return roundOneDecimal(opm)
  }

  /**
   * Formats OPM for display (1 decimal place, or "N/A" if unavailable).
   */
  fun formatOpm(opm: Double?): String {
    if (opm == null || opm.isNaN() || opm.isInfinite()) return "N/A"
    val rounded = roundOneDecimal(opm)
    return String.format(Locale.US, "%.1f%%", rounded)
  }

  /**
   * Resolves the deterministic growth hurdle threshold according to the 16-Point FS model:
   * 1. Revenue Growth > 10%
   * 2. Operating Profit / OPM Growth > 25%
   * 3. PAT Growth > 10%
   * 4. Diluted EPS Growth > 10%
   */
  fun resolveMetricThreshold(metricName: String): Double {
    val lower = metricName.lowercase(Locale.US)
    return when {
      lower.contains("operating") || lower.contains("opm") -> 25.0
      lower.contains("revenue") || lower.contains("sales") -> 10.0
      lower.contains("pat") || lower.contains("profit") -> 10.0
      lower.contains("eps") -> 10.0
      else -> 10.0
    }
  }

  /**
   * Evaluates a single cell independently:
   * 1 point if threshold is met, otherwise 0.
   * If data is unavailable (N/A), returns null (never fabricated or treated as verified zero).
   */
  fun evaluateCellScore(
    metricName: String,
    timeframe: String,
    cell: GrowthCellValue,
    threshold: Double
  ): FundamentalCellScore {
    val isUnavailable = cell.state == GrowthValueState.NA ||
      cell.displayText == "N/A" ||
      (cell.rawPercentage == null && cell.state != GrowthValueState.TURNAROUND && cell.state != GrowthValueState.LOSS)

    if (isUnavailable) {
      return FundamentalCellScore(
        metricName = metricName,
        timeframe = timeframe,
        cell = cell,
        threshold = threshold,
        score = null,
        isPassed = false
      )
    }

    val score = when {
      cell.state == GrowthValueState.LOSS -> 0
      cell.state == GrowthValueState.TURNAROUND -> 1
      cell.rawPercentage != null -> if (cell.rawPercentage > threshold) 1 else 0
      else -> null
    }

    return FundamentalCellScore(
      metricName = metricName,
      timeframe = timeframe,
      cell = cell,
      threshold = threshold,
      score = score,
      isPassed = score == 1
    )
  }

  /**
   * Calculates the Custom 16-Point Fundamental Growth Score (FS) across the 4 P&L metrics and
   * 4 standardized timeframes (`QOQ | quarterly YOY | TTM YoY | YOY`):
   *
   * 1. Revenue Growth >10%: 4 points (1 pt each for QOQ, quarterly YOY, TTM YoY, Annual YOY)
   * 2. Operating Profit / OPM Growth >25%: 4 points (1 pt each)
   * 3. PAT Growth >10%: 4 points (1 pt each)
   * 4. Diluted EPS Growth >10%: 4 points (1 pt each)
   *
   * Total = 16 points.
   *
   * Rating bands:
   * - Strong: >= 75% (12 to 16 points)
   * - Good: >= 56% and < 75% (9 to 11 points)
   * - Average: >= 37.5% and < 56% (6 to 8 points)
   * - Weak: < 37.5% (0 to 5 points)
   * - N/A if all cells unavailable
   */
  fun calculateSixteenPointGrowthScore(growthBreakdown: List<FinancialMetricGrowth>): SixteenPointGrowthScore {
    val canonicalMetrics = listOf("Revenue", "Operating Profit", "PAT", "Diluted EPS")

    val scoredRows = canonicalMetrics.map { canonicalName ->
      val matchedRow = growthBreakdown.firstOrNull {
        it.metricName.contains(canonicalName, ignoreCase = true) ||
          (canonicalName == "PAT" && it.metricName.contains("Net Profit", ignoreCase = true)) ||
          (canonicalName == "Revenue" && it.metricName.contains("Sales", ignoreCase = true))
      } ?: FinancialMetricGrowth(metricName = canonicalName)

      val threshold = resolveMetricThreshold(canonicalName)

      val qoqScore = evaluateCellScore(canonicalName, "QOQ", matchedRow.qoq, threshold)
      val quarterlyYoYScore = evaluateCellScore(canonicalName, "quarterly YOY", matchedRow.quarterlyYoY, threshold)
      val ttmYoYScore = evaluateCellScore(canonicalName, "TTM YoY", matchedRow.ttmYoY, threshold)
      val yoyScore = evaluateCellScore(canonicalName, "YOY", matchedRow.yoy, threshold)

      val rowCells = listOf(qoqScore, quarterlyYoYScore, ttmYoYScore, yoyScore)
      val rowPoints = rowCells.mapNotNull { it.score }.sum()
      val maxRowPoints = rowCells.count { it.score != null }

      FundamentalMetricScoreRow(
        metricName = canonicalName,
        threshold = threshold,
        qoqScore = qoqScore,
        quarterlyYoYScore = quarterlyYoYScore,
        ttmYoYScore = ttmYoYScore,
        yoyScore = yoyScore,
        rowPoints = rowPoints,
        maxRowPoints = maxRowPoints
      )
    }

    val allCells = scoredRows.flatMap { listOf(it.qoqScore, it.quarterlyYoYScore, it.ttmYoYScore, it.yoyScore) }
    val validCells = allCells.filter { it.score != null }
    val isAllNa = validCells.isEmpty()
    val totalScore = validCells.sumOf { it.score ?: 0 }
    // Re-normalize denominator strictly over available (non-null) cells so missing N/A metrics never drag the score down.
    val maxPossibleScore = validCells.size
    val percentage = if (isAllNa) 0.0 else roundOneDecimal((totalScore.toDouble() / maxPossibleScore.toDouble()) * 100.0)

    val rating = when {
      isAllNa -> "N/A"
      percentage >= 75.0 -> "Strong"
      percentage >= 56.0 -> "Good"
      percentage >= 37.5 -> "Average"
      else -> "Weak"
    }

    // Momentum breakdown over available cells only (N/A excluded from denominator)
    val quarterlyMomentumScore = scoredRows.sumOf { (it.qoqScore.score ?: 0) + (it.quarterlyYoYScore.score ?: 0) }
    val quarterlyMaxScore = scoredRows.sumOf {
      (if (it.qoqScore.score != null) 1 else 0) + (if (it.quarterlyYoYScore.score != null) 1 else 0)
    }
    val longTermScore = scoredRows.sumOf { (it.ttmYoYScore.score ?: 0) + (it.yoyScore.score ?: 0) }
    val longTermMaxScore = scoredRows.sumOf {
      (if (it.ttmYoYScore.score != null) 1 else 0) + (if (it.yoyScore.score != null) 1 else 0)
    }
    val quarterlyRate = if (quarterlyMaxScore > 0) quarterlyMomentumScore.toDouble() / quarterlyMaxScore else null
    val longTermRate = if (longTermMaxScore > 0) longTermScore.toDouble() / longTermMaxScore else null

    val momentumExplanation = when {
      isAllNa -> "Verified historical financial data unavailable."
      quarterlyRate != null && longTermRate != null && quarterlyRate > longTermRate + 0.001 ->
        "Quarterly momentum ($quarterlyMomentumScore/$quarterlyMaxScore pts) outpaces TTM/Annual performance ($longTermScore/$longTermMaxScore pts), signaling accelerating near-term growth. Missing (N/A) cells are excluded."
      quarterlyRate != null && longTermRate != null && quarterlyRate < longTermRate - 0.001 ->
        "Long-term annual performance ($longTermScore/$longTermMaxScore pts) remains solid, while quarterly momentum ($quarterlyMomentumScore/$quarterlyMaxScore pts) slowed below hurdle thresholds. Missing (N/A) cells are excluded."
      quarterlyRate != null && quarterlyRate >= 0.75 ->
        "Robust double-engine compounding across available quarterly ($quarterlyMomentumScore/$quarterlyMaxScore pts) and annual/TTM ($longTermScore/$longTermMaxScore pts) metrics."
      else ->
        "Growth across available quarterly ($quarterlyMomentumScore/$quarterlyMaxScore pts) and annual/TTM ($longTermScore/$longTermMaxScore pts) metrics; missing (N/A) data excluded from penalty."
    }

    // Deterministic Key Growth Drivers
    val drivers = mutableListOf<String>()
    for (r in scoredRows) {
      val rowEntries = listOf(
        "QoQ" to r.qoqScore,
        "quarterly YoY" to r.quarterlyYoYScore,
        "TTM YoY" to r.ttmYoYScore,
        "YoY" to r.yoyScore
      )
      val availableCount = rowEntries.count { it.second.score != null }
      val passedTimeframes = rowEntries.filter { it.second.isPassed }

      if (availableCount > 0 && passedTimeframes.size == availableCount) {
        val label = if (availableCount == 4) "all 4 timeframes" else "all $availableCount available timeframe(s)"
        drivers.add("${r.metricName} swept $label exceeding >${r.threshold.toInt()}% hurdle")
      } else if (passedTimeframes.isNotEmpty()) {
        val tfNames = passedTimeframes.joinToString(", ") { "${it.first} (${it.second.cell.displayText})" }
        drivers.add("${r.metricName} surged in $tfNames (hurdle >${r.threshold.toInt()}%)")
      }
    }
    if (drivers.isEmpty() && !isAllNa) {
      drivers.add("No available metric cleared its target growth hurdle in the evaluated periods")
    }

    // Deterministic Weaknesses (strictly over available cells — N/A cells are skipped)
    val weaknesses = mutableListOf<String>()
    for (r in scoredRows) {
      val failedCells = listOf(
        "QoQ" to r.qoqScore,
        "quarterly YoY" to r.quarterlyYoYScore,
        "TTM YoY" to r.ttmYoYScore,
        "YoY" to r.yoyScore
      ).filter { it.second.score == 0 }

      val contractions = failedCells.filter {
        it.second.cell.state == GrowthValueState.NEGATIVE ||
          it.second.cell.state == GrowthValueState.LOSS ||
          (it.second.cell.rawPercentage != null && it.second.cell.rawPercentage!! < 0.0)
      }
      val belowHurdle = failedCells.filter { it !in contractions }

      if (contractions.isNotEmpty()) {
        val items = contractions.joinToString(", ") { "${it.first} (${it.second.cell.displayText})" }
        weaknesses.add("${r.metricName} contracted in $items")
      }
      if (belowHurdle.isNotEmpty()) {
        val items = belowHurdle.joinToString(", ") { "${it.first} (${it.second.cell.displayText})" }
        weaknesses.add("${r.metricName} lagged >${r.threshold.toInt()}% hurdle in $items")
      }
    }
    if (weaknesses.isEmpty() && !isAllNa) {
      weaknesses.add("Zero weaknesses: all available metrics satisfied hurdle rates")
    }

    return SixteenPointGrowthScore(
      totalScore = totalScore,
      maxPossibleScore = maxPossibleScore,
      percentage = percentage,
      rating = rating,
      rows = scoredRows,
      quarterlyMomentumScore = quarterlyMomentumScore,
      longTermScore = longTermScore,
      keyDrivers = drivers,
      weaknesses = weaknesses,
      momentumExplanation = momentumExplanation,
      isAllNa = isAllNa,
      quarterlyMaxScore = quarterlyMaxScore,
      longTermMaxScore = longTermMaxScore
    )
  }

  /**
   * Deterministic JavaScript calculation functions matching the Kotlin formulas for WebView usage.
   */
  const val JS_FINANCIAL_CALCULATION_ENGINE = """
    (function() {
      if (window.FinancialCalc) return;
      function round1(val) {
        return Math.round(val * 10) / 10;
      }
      function formatPct(raw) {
        if (raw === null || raw === undefined || isNaN(raw) || !isFinite(raw)) {
          return { text: 'N/A', color: '#94A3B8', state: 'NA' };
        }
        var r = round1(raw);
        if (r > 0) {
          return { text: '+' + r.toFixed(1) + '%', color: '#10B981', state: 'POSITIVE' };
        } else if (r < 0) {
          return { text: r.toFixed(1) + '%', color: '#EF4444', state: 'NEGATIVE' };
        } else {
          return { text: '0.0%', color: '#94A3B8', state: 'ZERO' };
        }
      }
      function calculatePeriodGrowth(baseVal, currVal) {
        if (baseVal === null || baseVal === undefined || currVal === null || currVal === undefined ||
            isNaN(baseVal) || isNaN(currVal)) {
          return { text: 'N/A', color: '#94A3B8', state: 'NA' };
        }
        if (currVal < 0) {
          return { text: 'Loss', color: '#EF4444', state: 'LOSS' };
        }
        if (baseVal <= 0 && currVal > 0) {
          return { text: 'Turnaround', color: '#10B981', state: 'TURNAROUND' };
        }
        if (baseVal <= 0) {
          return { text: 'N/A', color: '#94A3B8', state: 'NA' };
        }
        var pct = ((currVal - baseVal) / Math.abs(baseVal)) * 100;
        return formatPct(pct);
      }
      function calculateQoQ(prevQ, currQ) {
        return calculatePeriodGrowth(prevQ, currQ);
      }
      function calculateQuarterlyYoY(yearAgoQ, currQ) {
        return calculatePeriodGrowth(yearAgoQ, currQ);
      }
      function calculateTtmYoY(prevTtm, currTtm) {
        return calculatePeriodGrowth(prevTtm, currTtm);
      }
      function calculateYoY(prevAnnual, currAnnual) {
        return calculatePeriodGrowth(prevAnnual, currAnnual);
      }
      function calculateCagr(startVal, endVal, years) {
        if (startVal === null || startVal === undefined || endVal === null || endVal === undefined ||
            isNaN(startVal) || isNaN(endVal) || years <= 0) {
          return { text: 'N/A', color: '#94A3B8', state: 'NA' };
        }
        if (endVal < 0) {
          return { text: 'Loss', color: '#EF4444', state: 'LOSS' };
        }
        if (startVal <= 0 && endVal > 0) {
          return { text: 'Turnaround', color: '#10B981', state: 'TURNAROUND' };
        }
        if (endVal === 0 || startVal <= 0) {
          return { text: 'N/A', color: '#94A3B8', state: 'NA' };
        }
        var cagr = (Math.pow(endVal / startVal, 1 / years) - 1) * 100;
        return formatPct(cagr);
      }
      function calculateOpm(ttmOperatingProfit, ttmRevenue) {
        if (ttmOperatingProfit === null || ttmOperatingProfit === undefined ||
            ttmRevenue === null || ttmRevenue === undefined ||
            isNaN(ttmOperatingProfit) || isNaN(ttmRevenue) || ttmRevenue <= 0) {
          return null;
        }
        return round1((ttmOperatingProfit / ttmRevenue) * 100);
      }
      window.FinancialCalc = {
        calculateQoQ: calculateQoQ,
        calculateQuarterlyYoY: calculateQuarterlyYoY,
        calculateTtmYoY: calculateTtmYoY,
        calculateYoY: calculateYoY,
        calculateCagr: calculateCagr,
        calculateOpm: calculateOpm,
        formatPct: formatPct
      };
    })();
  """
}
