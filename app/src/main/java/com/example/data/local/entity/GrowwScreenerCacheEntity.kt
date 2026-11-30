package com.example.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.example.data.network.GrowwScreenerSnapshot
import com.example.data.network.GrowwStockItem
import com.squareup.moshi.Moshi

/**
 * Room entity representing the persisted local cache of Groww Screener results.
 * Allows the screener to load instantly on app restart, work offline or on network failure,
 * and display a clear "Local Cache" indicator vs "Live Data".
 */
@Entity(tableName = "groww_screener_cache")
data class GrowwScreenerCacheEntity(
  @PrimaryKey val id: String = "latest_snapshot",
  val topGainersJson: String,
  val mostBoughtJson: String,
  val volumeShockersJson: String,
  val intradayJson: String,
  val lastUpdatedIst: String,
  val dataSourceLabel: String,
  val isRealtimeAuthorized: Boolean = true,
  val cachedAtMillis: Long = System.currentTimeMillis()
) {

  fun toSnapshot(): GrowwScreenerSnapshot {
    return GrowwScreenerSnapshot(
      topGainers = decodeStockList(topGainersJson),
      mostBoughtStocks = decodeStockList(mostBoughtJson),
      volumeShockers = decodeStockList(volumeShockersJson),
      intradayStocks = decodeStockList(intradayJson),
      lastUpdatedIst = lastUpdatedIst,
      dataSourceLabel = dataSourceLabel,
      isRealtimeAuthorized = isRealtimeAuthorized,
      timestampMs = cachedAtMillis
    )
  }

  companion object {
    private val moshi: Moshi by lazy { Moshi.Builder().build() }
    private val listAdapter by lazy { moshi.adapter(List::class.java) }

    fun fromSnapshot(
      snapshot: GrowwScreenerSnapshot,
      id: String = "latest_snapshot",
      cachedAtMillis: Long = System.currentTimeMillis()
    ): GrowwScreenerCacheEntity {
      return GrowwScreenerCacheEntity(
        id = id,
        topGainersJson = encodeStockList(snapshot.topGainers),
        mostBoughtJson = encodeStockList(snapshot.mostBoughtStocks),
        volumeShockersJson = encodeStockList(snapshot.volumeShockers),
        intradayJson = encodeStockList(snapshot.intradayStocks),
        lastUpdatedIst = snapshot.lastUpdatedIst,
        dataSourceLabel = snapshot.dataSourceLabel,
        isRealtimeAuthorized = snapshot.isRealtimeAuthorized,
        cachedAtMillis = cachedAtMillis
      )
    }

    fun encodeStockList(items: List<GrowwStockItem>): String {
      if (items.isEmpty()) return "[]"
      val rawList = items.map { item ->
        buildMap<String, Any> {
          put("symbol", item.symbol)
          put("name", item.companyName)
          put("ltp", item.ltp)
          put("priceChangePercent", item.priceChangePercent)
          put("volumeChangePercent", item.volumeChangePercent)
          put("volume", item.volume)
          put("avgVolume", item.avgVolume)
          put("exchange", item.exchange)
          put("mcap", item.marketCapCrores)
          put("rating", item.technicalRating)
          put("sparkline", item.sparklinePoints.map { it.toDouble() })
          put("isRealtimeAuthorized", item.isRealtimeAuthorized)
          put("exchangeTimestamp", item.exchangeTimestamp)
          item.fundamentalScore?.let { put("fundamentalScore", it) }
          item.fundamentalPercent?.let { put("fundamentalPercent", it) }
          put("fundamentalRating", item.fundamentalRating)
          if (item.open > 0.0) put("open", item.open)
          if (item.dayHigh > 0.0) put("dayHigh", item.dayHigh)
          if (item.dayLow > 0.0) put("dayLow", item.dayLow)
          if (item.prevClose > 0.0) put("prevClose", item.prevClose)
          if (item.high52W > 0.0) put("high52W", item.high52W)
          if (item.low52W > 0.0) put("low52W", item.low52W)
          item.downFrom52WHighPct?.let { put("downFrom52WHighPct", it) }
          item.upFrom52WLowPct?.let { put("upFrom52WLowPct", it) }
          item.rsi?.let { put("rsi", it) }
          item.ema20?.let { put("ema20", it) }
          item.ema50?.let { put("ema50", it) }
          item.ema200?.let { put("ema200", it) }
          item.vwap?.let { put("vwap", it) }
        }
      }
      return listAdapter.toJson(rawList)
    }

    @Suppress("UNCHECKED_CAST")
    fun decodeStockList(jsonStr: String): List<GrowwStockItem> {
      if (jsonStr.isBlank() || jsonStr == "[]") return emptyList()
      return try {
        val rawList = listAdapter.fromJson(jsonStr) as? List<Map<String, Any>> ?: return emptyList()
        rawList.mapNotNull { map ->
          val sym = map["symbol"] as? String ?: return@mapNotNull null
          val name = map["name"] as? String ?: sym
          val ltp = (map["ltp"] as? Number)?.toDouble() ?: 0.0
          val chg = (map["priceChangePercent"] as? Number)?.toDouble() ?: 0.0
          val volChg = (map["volumeChangePercent"] as? Number)?.toDouble() ?: 0.0
          val vol = (map["volume"] as? Number)?.toLong() ?: 0L
          val avgVol = (map["avgVolume"] as? Number)?.toLong() ?: vol
          val exchange = map["exchange"] as? String ?: "NSE"
          val mcap = (map["mcap"] as? Number)?.toDouble() ?: 1500.0
          val rating = map["rating"] as? String ?: "BUY"
          val sparklineRaw = (map["sparkline"] as? List<*>)?.mapNotNull { (it as? Number)?.toFloat() } ?: emptyList()
          val isAuth = map["isRealtimeAuthorized"] as? Boolean ?: true
          val ts = map["exchangeTimestamp"] as? String ?: "Live NSE"
          val fScore = (map["fundamentalScore"] as? Number)?.toInt()
          val fPercent = (map["fundamentalPercent"] as? Number)?.toDouble()
          val fRating = (map["fundamentalRating"] as? String)?.takeIf { it.isNotBlank() } ?: "N/A"
          val openVal = (map["open"] as? Number)?.toDouble() ?: 0.0
          val dayHighVal = (map["dayHigh"] as? Number)?.toDouble() ?: 0.0
          val dayLowVal = (map["dayLow"] as? Number)?.toDouble() ?: 0.0
          val prevCloseVal = (map["prevClose"] as? Number)?.toDouble() ?: 0.0
          val high52WVal = (map["high52W"] as? Number)?.toDouble() ?: 0.0
          val low52WVal = (map["low52W"] as? Number)?.toDouble() ?: 0.0
          val down52HighPct = (map["downFrom52WHighPct"] as? Number)?.toDouble()
          val up52LowPct = (map["upFrom52WLowPct"] as? Number)?.toDouble()
          val rsiVal = (map["rsi"] as? Number)?.toDouble()
          val ema20Val = (map["ema20"] as? Number)?.toDouble()
          val ema50Val = (map["ema50"] as? Number)?.toDouble()
          val ema200Val = (map["ema200"] as? Number)?.toDouble()
          val vwapVal = (map["vwap"] as? Number)?.toDouble()

          GrowwStockItem(
            symbol = sym,
            companyName = name,
            ltp = ltp,
            priceChangePercent = chg,
            volumeChangePercent = volChg,
            volume = vol,
            avgVolume = avgVol,
            exchange = exchange,
            marketCapCrores = mcap,
            technicalRating = rating,
            sparklinePoints = sparklineRaw,
            isRealtimeAuthorized = isAuth,
            exchangeTimestamp = ts,
            fundamentalScore = fScore,
            fundamentalPercent = fPercent,
            fundamentalRating = fRating,
            open = openVal,
            dayHigh = dayHighVal,
            dayLow = dayLowVal,
            prevClose = prevCloseVal,
            high52W = high52WVal,
            low52W = low52WVal,
            downFrom52WHighPct = down52HighPct,
            upFrom52WLowPct = up52LowPct,
            rsi = rsiVal,
            ema20 = ema20Val,
            ema50 = ema50Val,
            ema200 = ema200Val,
            vwap = vwapVal
          )
        }
      } catch (_: Exception) {
        emptyList()
      }
    }
  }
}
