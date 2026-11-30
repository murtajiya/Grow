package com.example

import com.example.data.local.entity.WatchlistFolderEntity
import com.example.data.model.WatchlistGroup
import com.example.data.network.TechnicalAnalysisEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TechnicalIndicatorsAndWatchlistTest {

  @Test
  fun testBollingerBandsCalculation() {
    val closes = listOf(
      100.0, 102.0, 101.0, 103.0, 105.0, 104.0, 106.0, 108.0, 107.0, 109.0,
      111.0, 110.0, 112.0, 114.0, 113.0, 115.0, 117.0, 116.0, 118.0, 120.0
    )
    val (upper, middle, lower) = TechnicalAnalysisEngine.calculateBollingerBands(closes, 20)

    assertTrue("Upper band should be strictly greater than middle SMA", upper > middle)
    assertTrue("Middle SMA should be strictly greater than lower band", middle > lower)
    assertEquals("Middle SMA should equal average of 20 closes", 109.55, middle, 0.05)
  }

  @Test
  fun testMacdCalculation() {
    val closes = (1..30).map { 100.0 + it * 1.5 }
    val (macdLine, signalLine, hist) = TechnicalAnalysisEngine.calculateMacd(closes)

    // With a strong upward trend, MACD line should be positive
    assertTrue("In strong uptrend, MACD line should be positive", macdLine > 0.0)
    // Histogram should be exact difference
    assertEquals("Histogram should equal macdLine - signalLine", macdLine - signalLine, hist, 0.01)
  }

  @Test
  fun testWatchlistFolderEntityDomainMapping() {
    val domainGroup = WatchlistGroup(
      id = "wl-breakouts",
      name = "Breakout Stocks",
      symbols = listOf("RELIANCE", "TCS", "INFY")
    )

    val entity = WatchlistFolderEntity.fromDomain(domainGroup)
    assertEquals("wl-breakouts", entity.id)
    assertEquals("Breakout Stocks", entity.name)
    assertEquals("RELIANCE,TCS,INFY", entity.symbolsCsv)

    val restoredDomain = entity.toDomain()
    assertEquals(domainGroup.id, restoredDomain.id)
    assertEquals(domainGroup.name, restoredDomain.name)
    assertEquals(listOf("RELIANCE", "TCS", "INFY"), restoredDomain.symbols)
  }

  @Test
  fun testWatchlistFolderEntityWithEmptySymbols() {
    val emptyGroup = WatchlistGroup(
      id = "wl-empty",
      name = "Empty Folder",
      symbols = emptyList()
    )

    val entity = WatchlistFolderEntity.fromDomain(emptyGroup)
    assertEquals("", entity.symbolsCsv)

    val restored = entity.toDomain()
    assertTrue(restored.symbols.isEmpty())
  }
}
