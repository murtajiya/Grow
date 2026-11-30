package com.example

import com.example.data.local.entity.CachedScannerEntity
import com.example.data.local.entity.CachedStockEntity
import com.example.data.local.entity.WatchlistTickerEntity
import com.example.data.model.Scanner
import com.example.data.model.Stock
import com.example.data.network.FinancialMarketApiService
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class RoomCacheEntityTest {

  @Test
  fun testCachedStockEntity_roundTripConversion() {
    val stock = Stock(
      symbol = "RELIANCE",
      name = "Reliance Industries Ltd",
      exchange = "NSE",
      price = 2950.50,
      change = 42.30,
      changePercent = 1.45,
      volume = 12500000L,
      avgVolume = 11000000L,
      rVol = 1.14,
      high52W = 3024.90,
      low52W = 2220.00,
      dayHigh = 2965.00,
      dayLow = 2915.00,
      open = 2920.00,
      prevClose = 2908.20,
      sector = "Energy & Petrochemicals",
      marketCapCategory = "Large Cap",
      rsi = 62.4,
      macdSignal = "Bullish",
      ema20 = 2910.0,
      ema50 = 2860.0,
      ema200 = 2650.0,
      vwap = 2942.10,
      supertrendSignal = "BUY",
      technicalRating = "Strong Buy",
      triggeredCondition = "Volume Breakout",
      extraIndicators = mapOf("vr" to "1.25", "dPct" to "1.45"),
      dataTimestampMillis = 1731110000000L
    )

    val entity = CachedStockEntity.fromDomain(stock)
    assertEquals("RELIANCE", entity.symbol)
    assertEquals(2950.50, entity.price, 0.001)
    assertEquals(1.45, entity.changePercent, 0.001)

    val restored = entity.toDomain()
    assertEquals(stock.symbol, restored.symbol)
    assertEquals(stock.price, restored.price, 0.001)
    assertEquals(stock.changePercent, restored.changePercent, 0.001)
    assertEquals(stock.volume, restored.volume)
    assertEquals(stock.sector, restored.sector)
    assertEquals(stock.rsi, restored.rsi, 0.01)
    assertEquals(stock.technicalRating, restored.technicalRating)
    assertEquals("1.25", restored.extraIndicators["vr"])
  }

  @Test
  fun testCachedScannerEntity_roundTripConversion() {
    val scanner = Scanner(
      id = "scan_breakout_1",
      title = "Multi-Timeframe Supertrend Breakout",
      description = "Volume > 2x average, RSI > 60 and Supertrend Buy",
      chartinkQuery = "bullish breakout scan query",
      category = "Breakout",
      timeframe = "15m",
      sentiment = "Bullish",
      stockSymbols = listOf("RELIANCE", "TCS", "INFY", "HDFCBANK")
    )

    val entity = CachedScannerEntity.fromDomain(scanner, dashboardId = "488230")
    assertEquals("scan_breakout_1", entity.id)
    assertEquals("488230", entity.dashboardId)

    val restored = entity.toDomain()
    assertEquals(scanner.id, restored.id)
    assertEquals(scanner.title, restored.title)
    assertEquals(4, restored.stockSymbols.size)
    assertEquals("RELIANCE", restored.stockSymbols[0])
    assertEquals("HDFCBANK", restored.stockSymbols[3])
  }

  @Test
  fun testWatchlistTickerEntity_andRetrofitService() {
    val ticker = WatchlistTickerEntity(
      symbol = "TATAMOTORS",
      name = "Tata Motors Ltd",
      exchange = "NSE",
      groupId = "wl_breakouts",
      addedAtMillis = 1731120000000L
    )
    assertEquals("TATAMOTORS", ticker.symbol)
    assertEquals("NSE", ticker.exchange)
    assertEquals("wl_breakouts", ticker.groupId)

    val service = FinancialMarketApiService.create(OkHttpClient())
    assertNotNull(service)
  }
}
