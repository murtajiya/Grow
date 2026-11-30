package com.example

import com.example.data.network.GrowwStockItem
import com.example.ui.components.GrowwFilterState
import com.example.ui.components.GrowwMatchMode
import com.example.ui.components.GrowwSortColumn
import com.example.ui.components.GrowwSortDirection
import com.example.ui.components.GrowwSortSpec
import com.example.ui.components.computeSparklineTrendDeltaPercent
import com.example.ui.components.nextGrowwSortSpec
import com.example.ui.components.processGrowwScreenerResults
import com.example.ui.components.sortGrowwStockItems
import org.junit.Assert.assertEquals
import org.junit.Test

class GrowwSortingAndMaxStocksTest {

  private fun stock(
    symbol: String,
    ltp: Double,
    pricePct: Double,
    volPct: Double,
    techRating: String,
    fsScore: Int?,
    fsPct: Double?,
    fsRating: String,
    sparkline: List<Float>,
    mcap: Double = 10_000.0
  ): GrowwStockItem {
    return GrowwStockItem(
      symbol = symbol,
      companyName = "$symbol Ltd",
      ltp = ltp,
      priceChangePercent = pricePct,
      volumeChangePercent = volPct,
      volume = 500_000L,
      avgVolume = 200_000L,
      marketCapCrores = mcap,
      technicalRating = techRating,
      sparklinePoints = sparkline,
      fundamentalScore = fsScore,
      fundamentalPercent = fsPct,
      fundamentalRating = fsRating
    )
  }

  private val sampleStocks = listOf(
    stock("TCS", 3900.0, 2.4, 85.0, "BUY", 10, 62.5, "VERY GOOD", listOf(3800f, 3840f, 3900f)),       // spark +2.63%
    stock("BEL", 310.0, 5.1, 210.0, "STRONG BUY", 14, 87.5, "EXCELLENT", listOf(290f, 300f, 310f)), // spark +6.90%
    stock("WIPRO", 520.0, -1.2, 65.0, "SELL", 4, 25.0, "AVERAGE", listOf(530f, 525f, 520f)),        // spark -1.89%
    stock("HAL", 4400.0, 1.1, 140.0, "NEUTRAL", 7, 43.8, "GOOD", listOf(4390f, 4395f, 4400f)),      // spark +0.23%
    stock("ZETA", 180.0, 6.2, 110.0, "STRONG SELL", null, null, "N/A", listOf(168f, 175f, 180f))    // spark +7.14%, N/A FS
  )

  @Test
  fun testAllSevenColumnsAscendingAndDescending() {
    // 1. Stock Name
    assertEquals(
      listOf("BEL", "HAL", "TCS", "WIPRO", "ZETA"),
      sortGrowwStockItems(sampleStocks, GrowwSortSpec(GrowwSortColumn.STOCK_NAME, GrowwSortDirection.ASCENDING)).map { it.symbol }
    )
    assertEquals(
      listOf("ZETA", "WIPRO", "TCS", "HAL", "BEL"),
      sortGrowwStockItems(sampleStocks, GrowwSortSpec(GrowwSortColumn.STOCK_NAME, GrowwSortDirection.DESCENDING)).map { it.symbol }
    )

    // 2. LTP
    assertEquals(
      listOf("ZETA", "BEL", "WIPRO", "TCS", "HAL"),
      sortGrowwStockItems(sampleStocks, GrowwSortSpec(GrowwSortColumn.LTP, GrowwSortDirection.ASCENDING)).map { it.symbol }
    )
    assertEquals(
      listOf("HAL", "TCS", "WIPRO", "BEL", "ZETA"),
      sortGrowwStockItems(sampleStocks, GrowwSortSpec(GrowwSortColumn.LTP, GrowwSortDirection.DESCENDING)).map { it.symbol }
    )

    // 3. Sparkline trajectory delta
    assertEquals(6.896, computeSparklineTrendDeltaPercent(sampleStocks[1]), 0.05)
    assertEquals(
      listOf("ZETA", "BEL", "TCS", "HAL", "WIPRO"),
      sortGrowwStockItems(sampleStocks, GrowwSortSpec(GrowwSortColumn.SPARKLINE, GrowwSortDirection.DESCENDING)).map { it.symbol }
    )
    assertEquals(
      listOf("WIPRO", "HAL", "TCS", "BEL", "ZETA"),
      sortGrowwStockItems(sampleStocks, GrowwSortSpec(GrowwSortColumn.SPARKLINE, GrowwSortDirection.ASCENDING)).map { it.symbol }
    )

    // 4. Price Change %
    assertEquals(
      listOf("ZETA", "BEL", "TCS", "HAL", "WIPRO"),
      sortGrowwStockItems(sampleStocks, GrowwSortSpec(GrowwSortColumn.PRICE_CHANGE, GrowwSortDirection.DESCENDING)).map { it.symbol }
    )
    assertEquals(
      listOf("WIPRO", "HAL", "TCS", "BEL", "ZETA"),
      sortGrowwStockItems(sampleStocks, GrowwSortSpec(GrowwSortColumn.PRICE_CHANGE, GrowwSortDirection.ASCENDING)).map { it.symbol }
    )

    // 5. Volume Change %
    assertEquals(
      listOf("BEL", "HAL", "ZETA", "TCS", "WIPRO"),
      sortGrowwStockItems(sampleStocks, GrowwSortSpec(GrowwSortColumn.VOLUME_CHANGE, GrowwSortDirection.DESCENDING)).map { it.symbol }
    )
    assertEquals(
      listOf("WIPRO", "TCS", "ZETA", "HAL", "BEL"),
      sortGrowwStockItems(sampleStocks, GrowwSortSpec(GrowwSortColumn.VOLUME_CHANGE, GrowwSortDirection.ASCENDING)).map { it.symbol }
    )

    // 6. Technical Rating (STRONG BUY > BUY > NEUTRAL > SELL > STRONG SELL)
    assertEquals(
      listOf("BEL", "TCS", "HAL", "WIPRO", "ZETA"),
      sortGrowwStockItems(sampleStocks, GrowwSortSpec(GrowwSortColumn.TECHNICAL_RATING, GrowwSortDirection.DESCENDING)).map { it.symbol }
    )
    assertEquals(
      listOf("ZETA", "WIPRO", "HAL", "TCS", "BEL"),
      sortGrowwStockItems(sampleStocks, GrowwSortSpec(GrowwSortColumn.TECHNICAL_RATING, GrowwSortDirection.ASCENDING)).map { it.symbol }
    )

    // 7. Fundamental Score (FS): verified rows sorted, unverified N/A row (ZETA) stays at the end in BOTH directions
    assertEquals(
      listOf("BEL", "TCS", "HAL", "WIPRO", "ZETA"),
      sortGrowwStockItems(sampleStocks, GrowwSortSpec(GrowwSortColumn.FUNDAMENTAL_SCORE, GrowwSortDirection.DESCENDING)).map { it.symbol }
    )
    assertEquals(
      listOf("WIPRO", "HAL", "TCS", "BEL", "ZETA"),
      sortGrowwStockItems(sampleStocks, GrowwSortSpec(GrowwSortColumn.FUNDAMENTAL_SCORE, GrowwSortDirection.ASCENDING)).map { it.symbol }
    )
  }

  @Test
  fun testNextGrowwSortSpecToggleBehavior() {
    val initial = GrowwSortSpec()
    // Stock Name starts ASCENDING, tapping again flips DESCENDING
    val nameAsc = nextGrowwSortSpec(initial, GrowwSortColumn.STOCK_NAME)
    assertEquals(GrowwSortSpec(GrowwSortColumn.STOCK_NAME, GrowwSortDirection.ASCENDING), nameAsc)
    val nameDesc = nextGrowwSortSpec(nameAsc, GrowwSortColumn.STOCK_NAME)
    assertEquals(GrowwSortSpec(GrowwSortColumn.STOCK_NAME, GrowwSortDirection.DESCENDING), nameDesc)

    // Numeric / Rating columns start DESCENDING, tapping again flips ASCENDING
    val fsDesc = nextGrowwSortSpec(nameDesc, GrowwSortColumn.FUNDAMENTAL_SCORE)
    assertEquals(GrowwSortSpec(GrowwSortColumn.FUNDAMENTAL_SCORE, GrowwSortDirection.DESCENDING), fsDesc)
    val fsAsc = nextGrowwSortSpec(fsDesc, GrowwSortColumn.FUNDAMENTAL_SCORE)
    assertEquals(GrowwSortSpec(GrowwSortColumn.FUNDAMENTAL_SCORE, GrowwSortDirection.ASCENDING), fsAsc)

    // Resetting returns DEFAULT
    val reset = nextGrowwSortSpec(fsAsc, GrowwSortColumn.DEFAULT)
    assertEquals(GrowwSortColumn.DEFAULT, reset.column)
  }

  @Test
  fun testFilterBeforeSortBeforeMaxStocksLimit() {
    // Build 65 candidate stocks: first 45 do NOT qualify (vol=40% / WEAK FS), last 20 DO qualify with strong FS & higher Rank
    val rawPool = (1..65).map { i ->
      val qualifies = i > 30 // 35 qualifying stocks total (indices 31..65)
      stock(
        symbol = "STK${i.toString().padStart(2, '0')}",
        ltp = 100.0 + i * 10.0,
        pricePct = i * 0.1,
        volPct = if (qualifies) 80.0 + i else 30.0,
        techRating = if (qualifies) (if (i >= 55) "STRONG BUY" else "BUY") else "SELL",
        fsScore = if (qualifies) (if (i >= 55) 14 else 10) else 2,
        fsPct = if (qualifies) (if (i >= 55) 87.5 else 62.5) else 12.5,
        fsRating = if (qualifies) (if (i >= 55) "EXCELLENT" else "VERY GOOD") else "WEAK",
        sparkline = listOf(100f, 100f + i),
        mcap = if (qualifies) 5000.0 else 500.0
      )
    }

    val strictFilter = GrowwFilterState(
      matchMode = GrowwMatchMode.MATCH_ALL,
      selectedMcaps = setOf(1000.0),
      selectedVols = setOf(50.0),
      selectedRatings = setOf("STRONG_BUY", "BUY"),
      selectedFundamentalRatings = setOf("VERY_GOOD", "EXCELLENT")
    )

    // With Max=20 & Price % DESCENDING -> must return STK65 down to STK46 (highest-ranked 20 of the 35 qualifying stocks)
    val top20 = processGrowwScreenerResults(
      items = rawPool,
      filter = strictFilter,
      sortSpec = GrowwSortSpec(GrowwSortColumn.PRICE_CHANGE, GrowwSortDirection.DESCENDING),
      maxStocks = 20
    )
    assertEquals(20, top20.size)
    assertEquals("STK65", top20.first().symbol)
    assertEquals("STK46", top20.last().symbol)

    // With Max=50 -> returns all 35 qualifying stocks
    val max50 = processGrowwScreenerResults(
      items = rawPool,
      filter = strictFilter,
      sortSpec = GrowwSortSpec(GrowwSortColumn.PRICE_CHANGE, GrowwSortDirection.DESCENDING),
      maxStocks = 50
    )
    assertEquals(35, max50.size)

    // With Max=All (null) -> returns all 35 qualifying stocks
    val maxAll = processGrowwScreenerResults(
      items = rawPool,
      filter = strictFilter,
      sortSpec = GrowwSortSpec(GrowwSortColumn.STOCK_NAME, GrowwSortDirection.ASCENDING),
      maxStocks = null
    )
    assertEquals(35, maxAll.size)
    assertEquals("STK31", maxAll.first().symbol)
    assertEquals("STK65", maxAll.last().symbol)
  }
}
