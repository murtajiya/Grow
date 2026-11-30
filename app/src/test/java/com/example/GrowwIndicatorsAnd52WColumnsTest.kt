package com.example

import com.example.data.local.entity.GrowwScreenerCacheEntity
import com.example.data.network.GrowwStockItem
import com.example.ui.components.GrowwFilterState
import com.example.ui.components.GrowwMatchMode
import com.example.ui.components.GrowwSavedFilterPreset
import com.example.ui.components.GrowwSortColumn
import com.example.ui.components.GrowwSortDirection
import com.example.ui.components.GrowwSortSpec
import com.example.ui.components.applyGrowwFilters
import com.example.ui.components.decodeGrowwSavedFilterPresets
import com.example.ui.components.encodeGrowwSavedFilterPresets
import com.example.ui.components.sortGrowwStockItems
import com.example.util.FinancialCalculationUtil
import com.example.util.GrowwComparisonOperator
import com.example.util.GrowwIndicatorAttribute
import com.example.util.GrowwIndicatorAttributeUtil
import com.example.util.GrowwIndicatorCondition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GrowwIndicatorsAnd52WColumnsTest {

  @Test
  fun testFinancialCalculationUtil_52WAndOhlcFormulas() {
    // H% = ((price - high52W) / high52W) * 100
    val hPct = FinancialCalculationUtil.calculateDownFrom52WHighPct(900.0, 1000.0)
    assertNotNull(hPct)
    assertEquals(-10.0, hPct!!, 0.001)

    // L% = ((price - low52W) / low52W) * 100
    val lPct = FinancialCalculationUtil.calculateUpFrom52WLowPct(150.0, 100.0)
    assertNotNull(lPct)
    assertEquals(50.0, lPct!!, 0.001)

    // Invalid / missing 52W inputs return null cleanly
    assertNull(FinancialCalculationUtil.calculateDownFrom52WHighPct(0.0, 1000.0))
    assertNull(FinancialCalculationUtil.calculateDownFrom52WHighPct(900.0, 0.0))
    assertNull(FinancialCalculationUtil.calculateUpFrom52WLowPct(0.0, 100.0))
    assertNull(FinancialCalculationUtil.calculateUpFrom52WLowPct(150.0, -5.0))

    // OHLC = (Open + High + Low + Close) / 4
    val ohlc = FinancialCalculationUtil.calculateOhlc4(100.0, 112.0, 96.0, 108.0)
    assertEquals(104.0, ohlc!!, 0.001)

    // HLC = (High + Low + Close) / 3  -> (112 + 96 + 108) / 3 = 105.3333 -> rounded to 105.33
    val hlc = FinancialCalculationUtil.calculateHlc3(112.0, 96.0, 108.0)
    assertEquals(105.33, hlc!!, 0.001)

    // HL = (High + Low) / 2
    val hl = FinancialCalculationUtil.calculateHl2(112.0, 96.0)
    assertEquals(104.0, hl!!, 0.001)

    // Invalid OHLC inputs return null cleanly
    assertNull(FinancialCalculationUtil.calculateOhlc4(0.0, 112.0, 96.0, 108.0))
    assertNull(FinancialCalculationUtil.calculateHlc3(112.0, 0.0, 108.0))
    assertNull(FinancialCalculationUtil.calculateHl2(0.0, 96.0))
  }

  @Test
  fun testGrowwIndicatorAttributeUtil_evaluatesOhlcHlcHlAnd52WConditions() {
    val strongTrend = GrowwStockItem(
      symbol = "BEL",
      companyName = "Bharat Electronics Ltd",
      ltp = 320.0,
      priceChangePercent = 4.5,
      volumeChangePercent = 140.0,
      volume = 2_000_000L,
      avgVolume = 800_000L,
      marketCapCrores = 220_000.0,
      technicalRating = "STRONG BUY",
      open = 304.0,
      dayHigh = 322.0,
      dayLow = 302.0,
      prevClose = 306.0,
      high52W = 340.0,
      low52W = 200.0,
      rsi = 68.5,
      ema20 = 305.0,
      ema50 = 290.0,
      ema200 = 265.0,
      vwap = 310.0
    )
    // Derived values for BEL:
    // OHLC = (304 + 322 + 302 + 320) / 4 = 312.0
    // HLC  = (322 + 302 + 320) / 3 = 314.6667
    // HL   = (322 + 302) / 2 = 312.0
    // H%   = ((320 - 340) / 340) * 100 = -5.882%
    // L%   = ((320 - 200) / 200) * 100 = +60.0%

    assertEquals(312.0, GrowwIndicatorAttributeUtil.resolveAttributeValue(strongTrend, GrowwIndicatorAttribute.OHLC)!!, 0.01)
    assertEquals(314.667, GrowwIndicatorAttributeUtil.resolveAttributeValue(strongTrend, GrowwIndicatorAttribute.HLC)!!, 0.01)
    assertEquals(312.0, GrowwIndicatorAttributeUtil.resolveAttributeValue(strongTrend, GrowwIndicatorAttribute.HL)!!, 0.01)
    assertEquals(-5.882, GrowwIndicatorAttributeUtil.resolveDownFrom52WHighPct(strongTrend)!!, 0.01)
    assertEquals(60.0, GrowwIndicatorAttributeUtil.resolveUpFrom52WLowPct(strongTrend)!!, 0.01)

    val condCloseGtOhlc = GrowwIndicatorCondition("c1", GrowwIndicatorAttribute.CLOSE, GrowwComparisonOperator.GT, GrowwIndicatorAttribute.OHLC)
    val condCloseGtHlc = GrowwIndicatorCondition("c2", GrowwIndicatorAttribute.CLOSE, GrowwComparisonOperator.GT, GrowwIndicatorAttribute.HLC)
    val condOhlcGtVwap = GrowwIndicatorCondition("c3", GrowwIndicatorAttribute.OHLC, GrowwComparisonOperator.GT, GrowwIndicatorAttribute.VWAP)
    val condNearHigh = GrowwIndicatorCondition("c4", GrowwIndicatorAttribute.DOWN_52W_HIGH_PCT, GrowwComparisonOperator.GTE, rhsConstantValue = -10.0)
    val condHigh52WMult = GrowwIndicatorCondition("c5", GrowwIndicatorAttribute.CLOSE, GrowwComparisonOperator.GTE, GrowwIndicatorAttribute.HIGH_52W, rhsMultiplier = 0.94)
    val condRsiGt70 = GrowwIndicatorCondition("c6", GrowwIndicatorAttribute.RSI_14, GrowwComparisonOperator.GT, rhsConstantValue = 70.0)

    assertTrue(GrowwIndicatorAttributeUtil.evaluateCondition(strongTrend, condCloseGtOhlc))
    assertTrue(GrowwIndicatorAttributeUtil.evaluateCondition(strongTrend, condCloseGtHlc))
    assertTrue(GrowwIndicatorAttributeUtil.evaluateCondition(strongTrend, condOhlcGtVwap))
    assertTrue(GrowwIndicatorAttributeUtil.evaluateCondition(strongTrend, condNearHigh))
    assertTrue(GrowwIndicatorAttributeUtil.evaluateCondition(strongTrend, condHigh52WMult)) // 320 >= 0.94 * 340 (319.6)
    assertFalse(GrowwIndicatorAttributeUtil.evaluateCondition(strongTrend, condRsiGt70))

    // Stock missing OHLC & 52W data evaluates conditions safely to false
    val unverified = GrowwStockItem("UNKNOWN", "Unknown Ltd", ltp = 100.0, priceChangePercent = 0.0, volumeChangePercent = 0.0, volume = 0L, avgVolume = 0L)
    assertFalse(GrowwIndicatorAttributeUtil.evaluateCondition(unverified, condCloseGtOhlc))
    assertFalse(GrowwIndicatorAttributeUtil.evaluateCondition(unverified, condNearHigh))
  }

  @Test
  fun testSortingBy52WHighAnd52WLow_keepsNaAtBottom() {
    val nearHigh = GrowwStockItem(
      symbol = "NEAR", companyName = "Near High", ltp = 950.0, priceChangePercent = 2.0, volumeChangePercent = 80.0,
      volume = 1000L, avgVolume = 500L, high52W = 1000.0, low52W = 500.0 // H% = -5%, L% = +90%
    )
    val midHigh = GrowwStockItem(
      symbol = "MID", companyName = "Mid High", ltp = 800.0, priceChangePercent = 1.0, volumeChangePercent = 60.0,
      volume = 1000L, avgVolume = 500L, high52W = 1000.0, low52W = 600.0 // H% = -20%, L% = +33.3%
    )
    val farHigh = GrowwStockItem(
      symbol = "FAR", companyName = "Far High", ltp = 600.0, priceChangePercent = -1.0, volumeChangePercent = 40.0,
      volume = 1000L, avgVolume = 500L, high52W = 1000.0, low52W = 550.0 // H% = -40%, L% = +9.1%
    )
    val missing52W = GrowwStockItem(
      symbol = "NA52", companyName = "No 52W", ltp = 250.0, priceChangePercent = 0.5, volumeChangePercent = 55.0,
      volume = 1000L, avgVolume = 500L
    )

    val list = listOf(missing52W, farHigh, midHigh, nearHigh)

    // H% Descending (closest to 52W high first: -5%, -20%, -40%, NA)
    assertEquals(
      listOf("NEAR", "MID", "FAR", "NA52"),
      sortGrowwStockItems(list, GrowwSortSpec(GrowwSortColumn.DOWN_52W_HIGH, GrowwSortDirection.DESCENDING)).map { it.symbol }
    )
    // H% Ascending (deepest pullback first: -40%, -20%, -5%, NA still last)
    assertEquals(
      listOf("FAR", "MID", "NEAR", "NA52"),
      sortGrowwStockItems(list, GrowwSortSpec(GrowwSortColumn.DOWN_52W_HIGH, GrowwSortDirection.ASCENDING)).map { it.symbol }
    )

    // L% Descending (+90%, +33.3%, +9.1%, NA)
    assertEquals(
      listOf("NEAR", "MID", "FAR", "NA52"),
      sortGrowwStockItems(list, GrowwSortSpec(GrowwSortColumn.UP_52W_LOW, GrowwSortDirection.DESCENDING)).map { it.symbol }
    )
    // L% Ascending (+9.1%, +33.3%, +90%, NA still last)
    assertEquals(
      listOf("FAR", "MID", "NEAR", "NA52"),
      sortGrowwStockItems(list, GrowwSortSpec(GrowwSortColumn.UP_52W_LOW, GrowwSortDirection.ASCENDING)).map { it.symbol }
    )
  }

  @Test
  fun testSavedFilterPresetsAndCache_roundTripWithIndicatorConditionsAnd52WFields() {
    val condOhlc = GrowwIndicatorCondition(
      id = "c_ohlc",
      lhs = GrowwIndicatorAttribute.CLOSE,
      operator = GrowwComparisonOperator.GT,
      rhsAttribute = GrowwIndicatorAttribute.OHLC
    )
    val condLPct = GrowwIndicatorCondition(
      id = "c_lpct",
      lhs = GrowwIndicatorAttribute.UP_52W_LOW_PCT,
      operator = GrowwComparisonOperator.GTE,
      rhsConstantValue = 25.0
    )

    val filterState = GrowwFilterState(
      matchMode = GrowwMatchMode.MATCH_ALL,
      selectedMcaps = setOf(1000.0),
      selectedVols = setOf(50.0),
      indicatorConditions = listOf(condOhlc, condLPct)
    )
    val preset = GrowwSavedFilterPreset(id = "p1", name = "OHLC Breakout", filter = filterState)
    val decodedPresets = decodeGrowwSavedFilterPresets(encodeGrowwSavedFilterPresets(listOf(preset)))
    assertEquals(1, decodedPresets.size)
    assertEquals(2, decodedPresets[0].filter.indicatorConditions.size)
    assertEquals("Close > OHLC", decodedPresets[0].filter.indicatorConditions[0].formatClause())
    assertEquals("L% >= 25%", decodedPresets[0].filter.indicatorConditions[1].formatClause())

    // Filtering honors indicator conditions
    val passing = GrowwStockItem(
      symbol = "PASS", companyName = "Pass Ltd", ltp = 150.0, priceChangePercent = 3.0, volumeChangePercent = 80.0,
      volume = 500_000L, avgVolume = 200_000L, marketCapCrores = 5000.0,
      open = 140.0, dayHigh = 152.0, dayLow = 138.0, prevClose = 145.0,
      high52W = 160.0, low52W = 100.0 // OHLC = 145.0 (< 150.0), L% = +50% (>= 25%)
    )
    val failing = passing.copy(
      symbol = "FAIL",
      ltp = 115.0, // OHLC = (140+152+138+115)/4 = 136.25 (> 115.0), L% = +15% (< 25%)
      low52W = 100.0
    )
    val filtered = applyGrowwFilters(listOf(passing, failing), filterState)
    assertEquals(listOf("PASS"), filtered.map { it.symbol })

    // Cache serialization roundtrip preserves OHLC / 52W / indicator fields
    val enrichedItem = passing.copy(
      downFrom52WHighPct = -6.25,
      upFrom52WLowPct = 50.0,
      rsi = 64.2,
      ema20 = 142.0,
      ema50 = 135.0,
      ema200 = 120.0,
      vwap = 146.5
    )
    val encodedJson = GrowwScreenerCacheEntity.encodeStockList(listOf(enrichedItem))
    val restored = GrowwScreenerCacheEntity.decodeStockList(encodedJson)
    assertEquals(1, restored.size)
    assertEquals(140.0, restored[0].open, 0.001)
    assertEquals(152.0, restored[0].dayHigh, 0.001)
    assertEquals(138.0, restored[0].dayLow, 0.001)
    assertEquals(160.0, restored[0].high52W, 0.001)
    assertEquals(100.0, restored[0].low52W, 0.001)
    assertEquals(-6.25, restored[0].downFrom52WHighPct!!, 0.001)
    assertEquals(50.0, restored[0].upFrom52WLowPct!!, 0.001)
    assertEquals(64.2, restored[0].rsi!!, 0.001)
    assertEquals(142.0, restored[0].ema20!!, 0.001)
    assertEquals(146.5, restored[0].vwap!!, 0.001)
  }
}
