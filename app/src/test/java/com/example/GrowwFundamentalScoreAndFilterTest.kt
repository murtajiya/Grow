package com.example

import com.example.data.local.entity.GrowwScreenerCacheEntity
import com.example.data.model.FinancialMetricGrowth
import com.example.data.model.FundamentalData
import com.example.data.network.GrowwMarketDataService
import com.example.data.network.GrowwScreenerSnapshot
import com.example.data.network.GrowwStockItem
import com.example.ui.components.GrowwFilterState
import com.example.ui.components.GrowwMatchMode
import com.example.ui.components.GrowwSavedFilterPreset
import com.example.ui.components.applyGrowwFilters
import com.example.ui.components.countActiveConditions
import com.example.ui.components.decodeGrowwSavedFilterPresets
import com.example.ui.components.encodeGrowwSavedFilterPresets
import com.example.ui.components.evaluateStockConditions
import com.example.util.FinancialCalculationUtil
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GrowwFundamentalScoreAndFilterTest {

  private fun buildMetricRow(
    name: String,
    qoq: Double?,
    qYoY: Double?,
    ttmYoY: Double?,
    yoy: Double?
  ): FinancialMetricGrowth {
    return FinancialMetricGrowth(
      metricName = name,
      qoq = FinancialCalculationUtil.formatPercentageCell(qoq),
      quarterlyYoY = FinancialCalculationUtil.formatPercentageCell(qYoY),
      ttmYoY = FinancialCalculationUtil.formatPercentageCell(ttmYoY),
      yoy = FinancialCalculationUtil.formatPercentageCell(yoy)
    )
  }

  @Test
  fun testVerifiedSixteenPointFundamentalScoreClassification() {
    // 1. EXCELLENT: >= 75% (e.g., 14/16 = 87.5%)
    val excellentData = FundamentalData(
      isVerified = true,
      growthBreakdown = listOf(
        buildMetricRow("Revenue", 15.0, 14.0, 12.0, 18.0), // 4 pts
        buildMetricRow("Operating Profit", 30.0, 28.0, 26.0, 10.0), // 3 pts (>25%)
        buildMetricRow("PAT", 22.0, 20.0, 15.0, 14.0), // 4 pts
        buildMetricRow("Diluted EPS", 21.0, 19.0, 14.0, 5.0) // 3 pts
      )
    )
    val excellentSummary = GrowwMarketDataService.computeVerifiedFundamentalScore(excellentData)
    assertEquals(14, excellentSummary.score)
    assertEquals(87.5, excellentSummary.percent ?: 0.0, 0.01)
    assertEquals("EXCELLENT", excellentSummary.rating)

    // 2. VERY GOOD: 9..11 / 16 (e.g., 10/16 = 62.5%)
    val veryGoodData = FundamentalData(
      isVerified = true,
      growthBreakdown = listOf(
        buildMetricRow("Revenue", 14.6, 12.3, 11.2, 15.8), // 4 pts
        buildMetricRow("Operating Profit", 50.0, 42.5, 3.9, 5.1), // 2 pts
        buildMetricRow("PAT", 131.8, 88.9, 3.5, -13.5), // 2 pts
        buildMetricRow("Diluted EPS", 131.1, 80.9, 1.9, -13.4) // 2 pts
      )
    )
    val veryGoodSummary = GrowwMarketDataService.computeVerifiedFundamentalScore(veryGoodData)
    assertEquals(10, veryGoodSummary.score)
    assertEquals(62.5, veryGoodSummary.percent ?: 0.0, 0.01)
    assertEquals("VERY GOOD", veryGoodSummary.rating)

    // 3. GOOD: 6..8 / 16 (e.g., 7/16 = 43.8%)
    val goodData = FundamentalData(
      isVerified = true,
      growthBreakdown = listOf(
        buildMetricRow("Revenue", 12.0, 11.0, 12.0, 5.0), // 3 pts
        buildMetricRow("Operating Profit", 27.0, 10.0, 8.0, 4.0), // 1 pt
        buildMetricRow("PAT", 15.0, 14.0, 2.0, -5.0), // 2 pts
        buildMetricRow("Diluted EPS", 12.0, 4.0, 3.0, -2.0) // 1 pt
      )
    )
    val goodSummary = GrowwMarketDataService.computeVerifiedFundamentalScore(goodData)
    assertEquals(7, goodSummary.score)
    assertEquals("GOOD", goodSummary.rating)

    // 4. AVERAGE: 3..5 / 16 (e.g., 4/16 = 25.0%)
    val averageData = FundamentalData(
      isVerified = true,
      growthBreakdown = listOf(
        buildMetricRow("Revenue", 12.0, 11.0, 4.0, 5.0), // 2 pts
        buildMetricRow("Operating Profit", 12.0, 10.0, 8.0, 4.0), // 0 pts
        buildMetricRow("PAT", 15.0, 4.0, 2.0, -5.0), // 1 pt
        buildMetricRow("Diluted EPS", 12.0, 4.0, 3.0, -2.0) // 1 pt
      )
    )
    val averageSummary = GrowwMarketDataService.computeVerifiedFundamentalScore(averageData)
    assertEquals(4, averageSummary.score)
    assertEquals("AVERAGE", averageSummary.rating)

    // 5. WEAK: < 3 / 16 (e.g., 1/16 = 6.3%)
    val weakData = FundamentalData(
      isVerified = true,
      growthBreakdown = listOf(
        buildMetricRow("Revenue", 12.0, 2.0, 4.0, 5.0), // 1 pt
        buildMetricRow("Operating Profit", 12.0, 10.0, 8.0, 4.0), // 0 pts
        buildMetricRow("PAT", 5.0, 4.0, 2.0, -5.0), // 0 pts
        buildMetricRow("Diluted EPS", 4.0, 4.0, 3.0, -2.0) // 0 pts
      )
    )
    val weakSummary = GrowwMarketDataService.computeVerifiedFundamentalScore(weakData)
    assertEquals(1, weakSummary.score)
    assertEquals("WEAK", weakSummary.rating)

    // 6. Unverified / Empty data MUST NEVER fabricate scores -> N/A
    val unverified = FundamentalData(isVerified = false, growthBreakdown = excellentData.growthBreakdown)
    val unverifiedSummary = GrowwMarketDataService.computeVerifiedFundamentalScore(unverified)
    assertNull(unverifiedSummary.score)
    assertNull(unverifiedSummary.percent)
    assertEquals("N/A", unverifiedSummary.rating)
  }

  @Test
  fun testCombinedTechnicalAndFundamentalScoreFilters() {
    val s1 = GrowwStockItem(
      symbol = "HAL",
      companyName = "Hindustan Aeronautics",
      ltp = 4450.0,
      priceChangePercent = 4.5,
      volumeChangePercent = 120.0,
      volume = 1200000L,
      avgVolume = 540000L,
      marketCapCrores = 310000.0,
      technicalRating = "STRONG BUY",
      fundamentalScore = 14,
      fundamentalPercent = 87.5,
      fundamentalRating = "EXCELLENT"
    )
    val s2 = GrowwStockItem(
      symbol = "TRENT",
      companyName = "Trent Ltd",
      ltp = 6200.0,
      priceChangePercent = 2.8,
      volumeChangePercent = 85.0,
      volume = 900000L,
      avgVolume = 480000L,
      marketCapCrores = 245000.0,
      technicalRating = "BUY",
      fundamentalScore = 10,
      fundamentalPercent = 62.5,
      fundamentalRating = "VERY GOOD"
    )
    val s3 = GrowwStockItem(
      symbol = "GOOD_TECH_GOOD_FS",
      companyName = "Average Peer",
      ltp = 500.0,
      priceChangePercent = 1.9,
      volumeChangePercent = 70.0,
      volume = 500000L,
      avgVolume = 290000L,
      marketCapCrores = 5000.0,
      technicalRating = "BUY",
      fundamentalScore = 7,
      fundamentalPercent = 43.8,
      fundamentalRating = "GOOD" // should NOT match VERY_GOOD!
    )
    val s4 = GrowwStockItem(
      symbol = "NO_FS_DATA",
      companyName = "Unverified Peer",
      ltp = 320.0,
      priceChangePercent = 3.2,
      volumeChangePercent = 95.0,
      volume = 600000L,
      avgVolume = 300000L,
      marketCapCrores = 4000.0,
      technicalRating = "STRONG BUY",
      fundamentalScore = null,
      fundamentalPercent = null,
      fundamentalRating = "N/A"
    )

    // Prompt scenario: Technical Rating = Strong Buy OR Buy, AND FS = Very Good OR Excellent
    val combinedFilter = GrowwFilterState(
      matchMode = GrowwMatchMode.MATCH_ALL,
      selectedMcaps = emptySet(),
      selectedVols = emptySet(),
      selectedRatings = setOf("STRONG_BUY", "BUY"),
      selectedFundamentalRatings = setOf("VERY_GOOD", "EXCELLENT")
    )
    assertEquals(2, countActiveConditions(combinedFilter))

    assertTrue(evaluateStockConditions(s1, combinedFilter))
    assertTrue(evaluateStockConditions(s2, combinedFilter))
    assertFalse(evaluateStockConditions(s3, combinedFilter)) // GOOD must NOT match VERY_GOOD
    assertFalse(evaluateStockConditions(s4, combinedFilter)) // N/A must NOT match

    val matchedAll = applyGrowwFilters(listOf(s1, s2, s3, s4), combinedFilter)
    assertEquals(listOf("HAL", "TRENT"), matchedAll.map { it.symbol })

    // ANY-N mode: At least 2 of 3 (Rating in {STRONG_BUY}, FS in {VERY_GOOD, EXCELLENT}, Vol > 80%)
    val atLeast2Filter = GrowwFilterState(
      matchMode = GrowwMatchMode.AT_LEAST_N,
      matchMinCount = 2,
      selectedMcaps = emptySet(),
      selectedRatings = setOf("STRONG_BUY"),
      selectedFundamentalRatings = setOf("VERY_GOOD", "EXCELLENT"),
      selectedVols = setOf(80.0)
    )
    assertEquals(3, countActiveConditions(atLeast2Filter))
    assertTrue(evaluateStockConditions(s1, atLeast2Filter)) // 3/3
    assertTrue(evaluateStockConditions(s2, atLeast2Filter)) // FS (yes) + Vol 85 (yes) -> 2/3
    assertFalse(evaluateStockConditions(s3, atLeast2Filter)) // 0/3
    assertTrue(evaluateStockConditions(s4, atLeast2Filter)) // STRONG_BUY (yes) + Vol 95 (yes) -> 2/3
  }

  @Test
  fun testSaveAndRestoreCustomFilterPresetsRoundTrip() {
    val preset1 = GrowwSavedFilterPreset(
      id = "p1",
      name = "Strong Buy + High FS",
      filter = GrowwFilterState(
        matchMode = GrowwMatchMode.MATCH_ALL,
        matchMinCount = 2,
        selectedMcaps = setOf(1000.0, 5000.0),
        selectedVols = setOf(50.0, 100.0),
        selectedPriceRanges = setOf("500_2000", "ABOVE_2000"),
        selectedRatings = setOf("STRONG_BUY", "BUY"),
        selectedFundamentalRatings = setOf("VERY_GOOD", "EXCELLENT"),
        selectedSectors = setOf("Tech & IT", "Infra & Capital")
      ),
      createdAtMs = 1731500000000L
    )
    val preset2 = GrowwSavedFilterPreset(
      id = "p2",
      name = "Any 2 Momentum",
      filter = GrowwFilterState(
        matchMode = GrowwMatchMode.AT_LEAST_N,
        matchMinCount = 2,
        selectedMcaps = setOf(500.0),
        selectedVols = setOf(200.0),
        selectedRatings = setOf("STRONG_BUY"),
        selectedFundamentalRatings = setOf("EXCELLENT")
      ),
      createdAtMs = 1731500005000L
    )

    val encoded = encodeGrowwSavedFilterPresets(listOf(preset1, preset2))
    val decoded = decodeGrowwSavedFilterPresets(encoded)

    assertEquals(2, decoded.size)
    assertEquals(preset1, decoded[0])
    assertEquals(preset2, decoded[1])
  }

  @Test
  fun testCacheEntityRoundTripWithFundamentalScore() {
    val item = GrowwStockItem(
      symbol = "BEL",
      companyName = "Bharat Electronics Ltd",
      ltp = 295.40,
      priceChangePercent = 3.8,
      volumeChangePercent = 140.5,
      volume = 2500000L,
      avgVolume = 1040000L,
      marketCapCrores = 225000.0,
      technicalRating = "STRONG BUY",
      sparklinePoints = listOf(284f, 288f, 295.4f),
      fundamentalScore = 13,
      fundamentalPercent = 81.3,
      fundamentalRating = "EXCELLENT"
    )
    val snapshot = GrowwScreenerSnapshot(
      topGainers = listOf(item),
      mostBoughtStocks = listOf(item),
      volumeShockers = listOf(item),
      intradayStocks = listOf(item),
      lastUpdatedIst = "10:15:00 AM IST",
      dataSourceLabel = "Authorized Real-Time Feed"
    )

    val entity = GrowwScreenerCacheEntity.fromSnapshot(snapshot)
    val restored = entity.toSnapshot()

    val restoredItem = restored.topGainers.first()
    assertEquals(13, restoredItem.fundamentalScore)
    assertEquals(81.3, restoredItem.fundamentalPercent ?: 0.0, 0.01)
    assertEquals("EXCELLENT", restoredItem.fundamentalRating)

    // Backward compatibility with legacy cached JSON lacking FS fields
    val legacyJson = """[{"symbol":"INFY","name":"Infosys","ltp":1800.0,"priceChangePercent":1.2,"volumeChangePercent":60.0,"volume":100000,"avgVolume":62500,"exchange":"NSE","mcap":780000.0,"rating":"BUY","sparkline":[1780,1800]}]"""
    val decodedLegacy = GrowwScreenerCacheEntity.decodeStockList(legacyJson)
    assertEquals(1, decodedLegacy.size)
    assertNull(decodedLegacy[0].fundamentalScore)
    assertNull(decodedLegacy[0].fundamentalPercent)
    assertEquals("N/A", decodedLegacy[0].fundamentalRating)
  }
}
