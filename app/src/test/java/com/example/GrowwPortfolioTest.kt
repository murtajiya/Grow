package com.example

import com.example.data.model.GrowwHoldingItem
import com.example.data.model.GrowwPortfolioSummary
import com.example.data.repository.GrowwPortfolioManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GrowwPortfolioTest {

  @Test
  fun testGrowwHoldingItemCalculations() {
    val holding = GrowwHoldingItem(
      symbol = "KPIGREEN",
      companyName = "KPI Green Energy",
      quantity = 25,
      avgPrice = 680.0,
      ltp = 782.0
    )

    assertEquals(17000.0, holding.investedAmount, 0.01)
    assertEquals(19550.0, holding.currentValue, 0.01)
    assertEquals(2550.0, holding.pnl, 0.01)
    assertEquals(15.0, holding.pnlPercent, 0.01)
  }

  @Test
  fun testGrowwPortfolioSummaryMetrics() {
    val h1 = GrowwHoldingItem(
      symbol = "KPIGREEN",
      companyName = "KPI Green Energy",
      quantity = 20,
      avgPrice = 500.0, // Invested: 10,000
      ltp = 600.0       // Value: 12,000 (+2,000)
    )
    val h2 = GrowwHoldingItem(
      symbol = "TDPOWERSYS",
      companyName = "TD Power Systems",
      quantity = 10,
      avgPrice = 300.0, // Invested: 3,000
      ltp = 270.0       // Value: 2,700 (-300)
    )

    val summary = GrowwPortfolioSummary(
      isLinked = true,
      holdings = listOf(h1, h2),
      lastSyncedIst = "11:00 AM"
    )

    assertEquals(2, summary.holdingsCount)
    assertEquals(13000.0, summary.totalInvested, 0.01)
    assertEquals(14700.0, summary.totalCurrentValue, 0.01)
    assertEquals(1700.0, summary.totalPnl, 0.01)
    // P&L % = 1700 / 13000 * 100 = 13.0769%
    assertEquals(13.1, summary.totalPnlPercent, 0.1)

    // Check symbol indexing and lookups
    assertTrue(summary.isHolding("kpigreen"))
    assertTrue(summary.isHolding("KPIGREEN"))
    assertTrue(summary.isHolding("TDPOWERSYS"))
    assertFalse(summary.isHolding("RELIANCE"))

    val lookedUp = summary.getHolding("kpigreen")
    assertNotNull(lookedUp)
    assertEquals(20, lookedUp?.quantity)
    assertEquals(500.0, lookedUp?.avgPrice ?: 0.0, 0.01)

    assertNull(summary.getHolding("TCS"))
  }

  @Test
  fun testDefaultGrowwSampleHoldings() {
    val presets = GrowwPortfolioManager.DEFAULT_GROWW_SAMPLE_HOLDINGS
    assertTrue(presets.isNotEmpty())
    assertEquals(5, presets.size)

    val symbols = presets.map { it.symbol }
    assertTrue(symbols.contains("KPIGREEN"))
    assertTrue(symbols.contains("TDPOWERSYS"))
    assertTrue(symbols.contains("PCJEWELLER"))
    assertTrue(symbols.contains("BSE"))
    assertTrue(symbols.contains("GNRL"))

    // Verify all have positive quantities and avg prices
    for (item in presets) {
      assertTrue("Item ${item.symbol} quantity must be > 0", item.quantity > 0)
      assertTrue("Item ${item.symbol} avg price must be > 0", item.avgPrice > 0.0)
      assertTrue("Item ${item.symbol} ltp must be > 0", item.ltp > 0.0)
    }
  }
}
