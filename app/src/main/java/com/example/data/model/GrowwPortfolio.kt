package com.example.data.model

import java.util.Locale

/**
 * Represents an individual stock holding linked from the user's Groww portfolio.
 */
data class GrowwHoldingItem(
  val symbol: String,
  val companyName: String = "",
  val quantity: Int = 1,
  val avgPrice: Double = 0.0,
  val ltp: Double = 0.0,
  val exchange: String = "NSE"
) {
  val investedAmount: Double = quantity * avgPrice
  val currentValue: Double = quantity * (if (ltp > 0.0) ltp else avgPrice)
  val pnl: Double = currentValue - investedAmount
  val pnlPercent: Double = if (investedAmount > 0.0) ((currentValue - investedAmount) / investedAmount) * 100.0 else 0.0
}

/**
 * Summary of the user's linked Groww portfolio.
 */
data class GrowwPortfolioSummary(
  val isLinked: Boolean = false,
  val holdings: List<GrowwHoldingItem> = emptyList(),
  val lastSyncedIst: String = ""
) {
  val holdingSymbols: Set<String> = holdings.map { it.symbol.uppercase(Locale.US).trim() }.toSet()
  val totalInvested: Double = holdings.sumOf { it.investedAmount }
  val totalCurrentValue: Double = holdings.sumOf { it.currentValue }
  val totalPnl: Double = totalCurrentValue - totalInvested
  val totalPnlPercent: Double = if (totalInvested > 0.0) ((totalCurrentValue - totalInvested) / totalInvested) * 100.0 else 0.0
  val holdingsCount: Int = holdings.size

  fun isHolding(symbol: String): Boolean =
    holdingSymbols.contains(symbol.uppercase(Locale.US).trim())

  fun getHolding(symbol: String): GrowwHoldingItem? =
    holdings.firstOrNull { it.symbol.equals(symbol.trim(), ignoreCase = true) }
}
