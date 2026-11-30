package com.example.data.repository

import com.example.data.model.FundamentalData
import com.example.data.network.FinancialFundamentalService
import com.example.util.GrowthCellValue

/**
 * Provides verified historical P&L fundamental data for a stock symbol.
 * Strictly adheres to Rule 1: Never invent, hardcode, or estimate values.
 * Returns cached verified data if already fetched from live financial APIs,
 * or an explicit `N/A` state until verified API data is loaded.
 */
object FundamentalDataFactory {

  fun forSymbol(symbol: String, name: String = "", price: Double = 0.0): FundamentalData {
    val cachedVerified = FinancialFundamentalService.getCachedVerifiedFundamentals(symbol)
    if (cachedVerified != null) {
      return cachedVerified
    }

    val cleanSym = symbol.trim().uppercase()
    val displayName = name.ifBlank { cleanSym }
    return FundamentalData(
      overallScore = null,
      growthClassification = "N/A",
      reportingPeriod = "N/A",
      ratingCategory = "Historical P&L ($displayName)",
      revenueGrowthYoY = GrowthCellValue.NA,
      netProfitGrowthYoY = GrowthCellValue.NA,
      threeYearProfitCagr = GrowthCellValue.NA,
      ttmRevenue = null,
      ttmOperatingProfit = null,
      ttmPat = null,
      ttmDilutedEps = null,
      operatingMargin = null,
      roe = null,
      roce = null,
      peRatio = null,
      industryPe = null,
      pbRatio = null,
      debtToEquity = null,
      interestCoverage = null,
      piotroskiFScore = null,
      promoterHolding = null,
      fiiHolding = null,
      diiHolding = null,
      publicHolding = null,
      growthVerdict = "Verified historical P&L metrics display N/A until fetched from financial statements.",
      growthBreakdown = FundamentalData.defaultEmptyBreakdown(),
      isVerified = false
    )
  }

  suspend fun fetchVerifiedForSymbol(
    symbol: String,
    name: String = "",
    price: Double = 0.0
  ): FundamentalData {
    val verified = FinancialFundamentalService.fetchVerifiedFundamentals(symbol)
    return verified ?: forSymbol(symbol, name, price)
  }
}
