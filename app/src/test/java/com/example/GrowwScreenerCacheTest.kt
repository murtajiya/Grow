package com.example

import com.example.data.local.dao.GrowwScreenerDao
import com.example.data.local.entity.GrowwScreenerCacheEntity
import com.example.data.network.GrowwScreenerSnapshot
import com.example.data.network.GrowwStockItem
import com.example.data.repository.GrowwScreenerCacheRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GrowwScreenerCacheTest {

  @Test
  fun testGrowwScreenerCacheEntity_roundTripConversion() {
    val stock1 = GrowwStockItem(
      symbol = "KPIGREEN",
      companyName = "KPI Green Energy Limited",
      ltp = 782.50,
      priceChangePercent = 8.4,
      volumeChangePercent = 95.2,
      volume = 1450000L,
      avgVolume = 740000L,
      exchange = "NSE",
      marketCapCrores = 4500.0,
      technicalRating = "STRONG BUY",
      sparklinePoints = listOf(720f, 740f, 765f, 782.5f),
      isRealtimeAuthorized = true,
      exchangeTimestamp = "11:20 AM IST"
    )

    val stock2 = GrowwStockItem(
      symbol = "TDPOWERSYS",
      companyName = "TD Power Systems Ltd",
      ltp = 385.20,
      priceChangePercent = 4.2,
      volumeChangePercent = 65.0,
      volume = 850000L,
      avgVolume = 515000L,
      exchange = "NSE",
      marketCapCrores = 2800.0,
      technicalRating = "BUY",
      sparklinePoints = listOf(370f, 375f, 385.2f),
      isRealtimeAuthorized = true,
      exchangeTimestamp = "11:20 AM IST"
    )

    val snapshot = GrowwScreenerSnapshot(
      topGainers = listOf(stock1),
      mostBoughtStocks = listOf(stock2),
      volumeShockers = listOf(stock1, stock2),
      intradayStocks = listOf(stock2),
      lastUpdatedIst = "11:20:00 AM IST",
      dataSourceLabel = "Authorized Real-Time Feed (NSE)",
      isRealtimeAuthorized = true,
      timestampMs = 1731110000000L
    )

    // Convert domain snapshot to Room entity
    val entity = GrowwScreenerCacheEntity.fromSnapshot(snapshot, cachedAtMillis = snapshot.timestampMs)
    assertEquals("latest_snapshot", entity.id)
    assertEquals("11:20:00 AM IST", entity.lastUpdatedIst)
    assertEquals("Authorized Real-Time Feed (NSE)", entity.dataSourceLabel)
    assertTrue(entity.isRealtimeAuthorized)
    assertEquals(1731110000000L, entity.cachedAtMillis)

    // Convert Room entity back to domain snapshot
    val restored = entity.toSnapshot()
    assertEquals(1, restored.topGainers.size)
    assertEquals(1, restored.mostBoughtStocks.size)
    assertEquals(2, restored.volumeShockers.size)
    assertEquals(1, restored.intradayStocks.size)

    val restoredGainer = restored.topGainers[0]
    assertEquals("KPIGREEN", restoredGainer.symbol)
    assertEquals("KPI Green Energy Limited", restoredGainer.companyName)
    assertEquals(782.50, restoredGainer.ltp, 0.01)
    assertEquals(8.4, restoredGainer.priceChangePercent, 0.01)
    assertEquals(95.2, restoredGainer.volumeChangePercent, 0.01)
    assertEquals(1450000L, restoredGainer.volume)
    assertEquals("STRONG BUY", restoredGainer.technicalRating)
    assertEquals(4, restoredGainer.sparklinePoints.size)
    assertEquals(782.5f, restoredGainer.sparklinePoints.last(), 0.1f)

    val restoredBought = restored.mostBoughtStocks[0]
    assertEquals("TDPOWERSYS", restoredBought.symbol)
    assertEquals(385.20, restoredBought.ltp, 0.01)
  }

  @Test
  fun testEncodeDecodeStockList_emptyAndResilience() {
    val emptyEncoded = GrowwScreenerCacheEntity.encodeStockList(emptyList())
    assertEquals("[]", emptyEncoded)

    val emptyDecoded = GrowwScreenerCacheEntity.decodeStockList(emptyEncoded)
    assertTrue(emptyDecoded.isEmpty())

    val blankDecoded = GrowwScreenerCacheEntity.decodeStockList("")
    assertTrue(blankDecoded.isEmpty())

    val invalidDecoded = GrowwScreenerCacheEntity.decodeStockList("not_a_json_array")
    assertTrue(invalidDecoded.isEmpty())
  }

  @Test
  fun testGrowwScreenerCacheRepository_operations() = runBlocking {
    val inMemoryStore = mutableMapOf<String, GrowwScreenerCacheEntity>()

    val fakeDao = object : GrowwScreenerDao {
      override suspend fun getLatestSnapshot(id: String): GrowwScreenerCacheEntity? = inMemoryStore[id]
      override fun observeLatestSnapshot(id: String): Flow<GrowwScreenerCacheEntity?> = flowOf(inMemoryStore[id])
      override suspend fun insertOrUpdateSnapshot(entity: GrowwScreenerCacheEntity) {
        inMemoryStore[entity.id] = entity
      }
      override suspend fun deleteSnapshot(id: String) {
        inMemoryStore.remove(id)
      }
      override suspend fun clearAll() {
        inMemoryStore.clear()
      }
    }

    val repository = GrowwScreenerCacheRepository(fakeDao)

    // Initially empty
    assertNull(repository.getCachedSnapshot())

    val stock = GrowwStockItem(
      symbol = "BSE",
      companyName = "BSE Limited",
      ltp = 4500.0,
      priceChangePercent = 5.0,
      volumeChangePercent = 80.0,
      volume = 500000L,
      avgVolume = 250000L
    )
    val snapshot = GrowwScreenerSnapshot(
      topGainers = listOf(stock),
      mostBoughtStocks = emptyList(),
      volumeShockers = emptyList(),
      intradayStocks = emptyList(),
      lastUpdatedIst = "09:30 AM IST",
      dataSourceLabel = "Live NSE"
    )

    // Save snapshot
    repository.saveSnapshot(snapshot)

    // Retrieve snapshot
    val retrieved = repository.getCachedSnapshot()
    assertNotNull(retrieved)
    assertEquals("09:30 AM IST", retrieved?.lastUpdatedIst)
    assertEquals(1, retrieved?.topGainers?.size)
    assertEquals("BSE", retrieved?.topGainers?.get(0)?.symbol)

    // Clear cache
    repository.clearCache()
    assertNull(repository.getCachedSnapshot())
  }
}
