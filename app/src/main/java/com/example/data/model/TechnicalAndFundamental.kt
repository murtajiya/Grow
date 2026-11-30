package com.example.data.model

import com.example.util.FinancialCalculationUtil
import com.example.util.GrowthCellValue

data class IndicatorRating(
  val name: String,
  val value: String,
  val action: String // "BUY", "SELL", "NEUTRAL"
)

data class TimeframeTechnicalRating(
  val timeframe: String, // "5m", "10m", "15m", "30m", "Daily", "Weekly"
  val summary: String, // "STRONG BUY", "BUY", "NEUTRAL", "SELL", "STRONG SELL"
  val score: Float, // -1.0f (Strong Sell) to +1.0f (Strong Buy)
  val score100: Int, // 0 to 100 normalized score
  val recommendation: String, // e.g. "Strong Buy (84/100)"
  val buyCount: Int,
  val neutralCount: Int,
  val sellCount: Int,
  val oscillatorsSummary: String,
  val oscillatorsBuy: Int,
  val oscillatorsNeutral: Int,
  val oscillatorsSell: Int,
  val oscillators: List<IndicatorRating>,
  val movingAveragesSummary: String,
  val movingAveragesBuy: Int,
  val movingAveragesNeutral: Int,
  val movingAveragesSell: Int,
  val movingAverages: List<IndicatorRating>
)

/**
 * Standardized Financial P&L Growth row with the four explicit columns:
 * `QOQ | quarterly YOY | TTM YoY | YOY`
 * (Also retains `cagr10Y`, `cagr5Y`, and `cagr3Y` for historical multi-year analysis).
 */
data class FinancialMetricGrowth(
  val metricName: String, // "Revenue", "Operating Profit", "PAT (Net Profit)", "Diluted EPS"
  val qoq: GrowthCellValue = GrowthCellValue.NA,
  val quarterlyYoY: GrowthCellValue = GrowthCellValue.NA,
  val ttmYoY: GrowthCellValue = GrowthCellValue.NA,
  val yoy: GrowthCellValue = GrowthCellValue.NA,
  val cagr10Y: GrowthCellValue = GrowthCellValue.NA,
  val cagr5Y: GrowthCellValue = GrowthCellValue.NA,
  val cagr3Y: GrowthCellValue = GrowthCellValue.NA
)

data class FundamentalData(
  val overallScore: Int? = null, // null when unverified / N/A
  val growthClassification: String = "N/A",
  val reportingPeriod: String = "N/A",
  val ratingCategory: String = "Verified Historical P&L",
  val revenueGrowthYoY: GrowthCellValue = GrowthCellValue.NA,
  val netProfitGrowthYoY: GrowthCellValue = GrowthCellValue.NA,
  val threeYearProfitCagr: GrowthCellValue = GrowthCellValue.NA,
  val ttmRevenue: Double? = null,
  val ttmOperatingProfit: Double? = null,
  val ttmPat: Double? = null,
  val ttmDilutedEps: Double? = null,
  // Dynamically calculated as (TTM Operating Profit / TTM Revenue) * 100
  val operatingMargin: Double? = FinancialCalculationUtil.calculateOpm(ttmOperatingProfit, ttmRevenue),
  val roe: Double? = null,
  val roce: Double? = null,
  val peRatio: Double? = null,
  val industryPe: Double? = null,
  val pbRatio: Double? = null,
  val debtToEquity: Double? = null,
  val interestCoverage: Double? = null,
  val piotroskiFScore: Int? = null,
  val promoterHolding: Double? = null,
  val promoterPrevHolding: Double? = null,
  val fiiHolding: Double? = null,
  val fiiPrevHolding: Double? = null,
  val diiHolding: Double? = null,
  val diiPrevHolding: Double? = null,
  val publicHolding: Double? = null,
  val publicPrevHolding: Double? = null,
  val shareholdingCurrQuarter: String? = null,
  val shareholdingPrevQuarter: String? = null,
  val growthVerdict: String = "Fetching verified historical P&L data...",
  val growthBreakdown: List<FinancialMetricGrowth> = defaultEmptyBreakdown(),
  val isVerified: Boolean = false
) {
  companion object {
    fun defaultEmptyBreakdown(): List<FinancialMetricGrowth> = listOf(
      FinancialMetricGrowth(metricName = "Revenue"),
      FinancialMetricGrowth(metricName = "Operating Profit"),
      FinancialMetricGrowth(metricName = "PAT"),
      FinancialMetricGrowth(metricName = "Diluted EPS")
    )
  }
}
